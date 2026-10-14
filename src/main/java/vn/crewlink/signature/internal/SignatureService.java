package vn.crewlink.signature.internal;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.signature.SignatureAdapter;
import vn.crewlink.signature.SignatureFinished;
import vn.crewlink.signature.SignatureGateway;
import vn.crewlink.signature.SignaturePermissions;
import vn.crewlink.storage.FileAccessType;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;

@Service
class SignatureService implements SignatureGateway {
	private final SignatureRequestRepository requests;
	private final SignatureMapper mapper;
	private final StorageService storage;
	private final DataScopeService scopes;
	private final AuditTrail audit;
	private final ApplicationEventPublisher events;
	private final List<SignatureAdapter> adapters;
	private final String providerCode;
	SignatureService(SignatureRequestRepository requests, SignatureMapper mapper, StorageService storage,
			DataScopeService scopes, AuditTrail audit, ApplicationEventPublisher events,
			List<SignatureAdapter> adapters, @Value("${crewlink.signature.provider:}") String providerCode) {
		this.requests = requests; this.mapper = mapper; this.storage = storage;
		this.scopes = scopes; this.audit = audit; this.events = events;
		this.adapters = adapters; this.providerCode = providerCode;
	}
	@Override
	@Transactional
	public UUID request(UUID tenantId, String documentType, UUID documentId, UUID unsignedFileId, UUID signerUserId) {
		scopes.requireCompany(SignaturePermissions.SIGNATURE_REQUEST, tenantId);
		if (documentType == null || !documentType.matches("[A-Z_]{2,80}")
				|| documentId == null || unsignedFileId == null || signerUserId == null)
			throw new IllegalArgumentException("Thông tin ký số không hợp lệ");
		var metadata = storage.getFile(unsignedFileId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu nguồn"));
		if (!metadata.tenantId().equals(tenantId) || metadata.accessType() != FileAccessType.PRIVATE_SIGNED)
			throw new org.springframework.security.access.AccessDeniedException("Tài liệu không thuộc tenant hoặc không riêng tư");
		storage.requireRead(unsignedFileId);
		byte[] document = read(unsignedFileId, metadata.sizeBytes());
		SignatureAdapter adapter = adapter();
		String ref = adapter.start(tenantId, document, signerUserId);
		if (ref == null || ref.isBlank()) throw new IllegalStateException("CA không trả mã giao dịch");
		SignatureRequest saved = requests.save(new SignatureRequest(tenantId, documentType, documentId,
				unsignedFileId, signerUserId, adapter.providerCode(), ref, hash(document)));
		audit.record(tenantId, AuditEntityTypes.SIGNATURE_REQUEST, saved.getId(), AuditActions.CREATED,
				java.util.Set.of("documentId", "unsignedFileId", "signerUserId", "providerCode"));
		return saved.getId();
	}
	@Transactional(readOnly = true)
	SignatureView get(UUID tenantId, UUID id) {
		scopes.requireCompany(SignaturePermissions.SIGNATURE_READ, tenantId);
		return mapper.toView(requests.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu ký")));
	}
	@Transactional
	SignatureView poll(UUID tenantId, UUID id) {
		scopes.requireCompany(SignaturePermissions.SIGNATURE_REQUEST, tenantId);
		SignatureRequest request = requests.lockByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu ký"));
		if (request.getStatus().equals("COMPLETED")) return mapper.toView(request);
		if (!request.getStatus().equals("PENDING")) throw new BusinessConflictException("Yêu cầu ký không còn hiệu lực");
		SignatureAdapter adapter = adapters.stream().filter(candidate -> candidate.providerCode().equals(request.getProviderCode()))
				.findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
						"Chưa cấu hình nhà cung cấp ký số"));
		var result = adapter.pollVerified(request.getProviderRef());
		if (result.isEmpty()) return mapper.toView(request);
		byte[] bytes = result.get().bytes();
		if (bytes == null || bytes.length < 5 || bytes.length > 20_000_000
				|| !new String(bytes, 0, 4, StandardCharsets.US_ASCII).equals("%PDF"))
			throw new BusinessConflictException("CA không trả PDF đã ký hợp lệ");
		var file = storage.store(tenantId, "signed-" + request.getDocumentId() + ".pdf", "application/pdf",
				new ByteArrayInputStream(bytes), bytes.length, FileCategory.CONTRACT,
				FileAccessType.PRIVATE_SIGNED, request.getSignerUserId());
		storage.bind(file.id(), tenantId, request.getDocumentType(), request.getDocumentId());
		Instant now = Instant.now();
		request.complete(file.id(), hash(bytes), now);
		audit.record(tenantId, AuditEntityTypes.SIGNATURE_REQUEST, id, AuditActions.COMPLETED,
				java.util.Set.of("signedFileId", "signedSha256", "status"));
		events.publishEvent(new SignatureFinished(id, tenantId, request.getDocumentType(),
				request.getDocumentId(), file.id(), now));
		return mapper.toView(request);
	}
	private SignatureAdapter adapter() {
		return adapters.stream().filter(candidate -> candidate.providerCode().equals(providerCode))
				.findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
						"Chưa cấu hình nhà cung cấp ký số"));
	}
	private byte[] read(UUID id, long size) {
		if (size > 20_000_000) throw new IllegalArgumentException("Tài liệu ký vượt 20 MB");
		try { return storage.loadAsResource(id).getInputStream().readAllBytes(); }
		catch (IOException ex) { throw new IllegalStateException("Không thể đọc tài liệu ký", ex); }
	}
	private String hash(byte[] bytes) {
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
		catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
	}
}
