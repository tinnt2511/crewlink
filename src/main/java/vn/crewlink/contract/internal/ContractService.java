package vn.crewlink.contract.internal;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.modulith.events.ApplicationModuleListener;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.contract.ContractPermissions;
import vn.crewlink.contract.ContractSettings;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.platform.SettingService;
import vn.crewlink.storage.FileAccessType;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;
import vn.crewlink.signature.SignatureFinished;
import vn.crewlink.signature.SignatureGateway;

@Service
class ContractService {
	private static final String DOCX_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
	private final ContractTemplateRepository templates;
	private final ContractDocumentRepository documents;
	private final ContractExpiryAlertRepository alerts;
	private final ContractMapper mapper;
	private final ContractRenderer renderer;
	private final EmployeeQuery employees;
	private final OrganizationQuery organizations;
	private final StorageService storage;
	private final DataScopeService scopes;
	private final SettingService settings;
	private final AuditTrail audit;
	private final JdbcTemplate jdbc;
	private final ContractRecordPolicy policy;
	private final SignatureGateway signatures;
	private final NotificationService notifications;
	private final UserDirectory users;
	private final ContractTemplateTextExtractor templateTextExtractor = new ContractTemplateTextExtractor();
	ContractService(ContractTemplateRepository templates, ContractDocumentRepository documents,
			ContractExpiryAlertRepository alerts, ContractMapper mapper, ContractRenderer renderer,
			EmployeeQuery employees, OrganizationQuery organizations, StorageService storage,
			DataScopeService scopes, SettingService settings, AuditTrail audit, JdbcTemplate jdbc,
			ContractRecordPolicy policy, SignatureGateway signatures, NotificationService notifications,
			UserDirectory users) {
		this.templates = templates; this.documents = documents; this.alerts = alerts;
		this.mapper = mapper; this.renderer = renderer; this.employees = employees;
		this.organizations = organizations; this.storage = storage; this.scopes = scopes;
		this.settings = settings; this.audit = audit; this.jdbc = jdbc; this.policy = policy;
		this.signatures = signatures; this.notifications = notifications; this.users = users;
	}
	@Transactional
	TemplateView addTemplate(UUID tenantId, TemplateRequest request) {
		scopes.requireCompany(ContractPermissions.CONTRACT_WRITE, tenantId);
		int next = templates.findFirstByTenantIdAndCodeOrderByVersionDesc(tenantId, request.code())
				.map(template -> template.getVersion() + 1).orElse(1);
		ContractTemplate saved = templates.save(new ContractTemplate(tenantId, request.code(), next,
				request.name(), request.body()));
		saved.termMonths(request.termMonths());
		audit.record(tenantId, AuditEntityTypes.CONTRACT_TEMPLATE, saved.getId(), AuditActions.CREATED, Set.of("code", "version", "name", "body", "termMonths"));
		return mapper.toView(saved);
	}
	@Transactional(readOnly = true)
	TemplateTextView parseTemplate(UUID tenantId, MultipartFile file) {
		scopes.requireCompany(ContractPermissions.CONTRACT_WRITE, tenantId);
		try {
			return new TemplateTextView(templateTextExtractor.extract(file.getOriginalFilename(), file.getBytes()));
		} catch (java.io.IOException ex) {
			throw new IllegalArgumentException("Không đọc được tệp mẫu. Vui lòng kiểm tra định dạng và thử lại.", ex);
		}
	}
	@Transactional(readOnly = true)
	List<TemplateView> templates(UUID tenantId) {
		scopes.requireCompany(ContractPermissions.CONTRACT_READ, tenantId);
		return templates.findByTenantIdOrderByCodeAscVersionDesc(tenantId).stream().map(mapper::toView).toList();
	}
	@Transactional
	ContractView create(UUID tenantId, ContractRequest request) {
		scopes.requireCompany(ContractPermissions.CONTRACT_WRITE, tenantId);
		var employee = employees.summary(request.employeeId());
		if (!tenantId.equals(employee.tenantId())) throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		if (request.effectiveTo() != null && request.effectiveTo().isBefore(request.effectiveFrom()))
			throw new IllegalArgumentException("Ngày hết hạn trước ngày bắt đầu");
		ContractTemplate template = templates.findByIdAndTenantId(request.templateId(), tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy mẫu hợp đồng"));
		String kind = "CONTRACT";
		if (request.parentContractId() != null) {
			ContractDocument parent = documents.findByIdAndTenantId(request.parentContractId(), tenantId)
					.orElseThrow(() -> new NoSuchElementException("Không tìm thấy hợp đồng gốc"));
			if (!parent.getEmployeeId().equals(employee.id()) || !parent.getStatus().equals("SIGNED"))
				throw new BusinessConflictException("Phụ lục cần hợp đồng đã ký của cùng nhân viên");
			kind = "ADDENDUM";
		}
		// Mẫu có thời hạn xác định thì hợp đồng không được để không thời hạn: tự tính từ ngày hiệu lực nếu không nhập.
		LocalDate effectiveTo = request.effectiveTo() != null ? request.effectiveTo()
				: template.getTermMonths() == null ? null : request.effectiveFrom().plusMonths(template.getTermMonths());
		byte[] content = renderer.render(template.getBody(), Map.of(
				"employeeName", employee.fullName(), "employeeCode", employee.code(),
				"tenantName", organizations.tenantName(tenantId),
				"effectiveFrom", request.effectiveFrom().toString(),
				"effectiveTo", effectiveTo == null ? "" : effectiveTo.toString(),
				"today", LocalDate.now().toString()));
		var file = storage.store(tenantId, template.getCode() + "-" + employee.code() + ".docx", DOCX_TYPE,
				new ByteArrayInputStream(content), content.length, FileCategory.CONTRACT,
				FileAccessType.PRIVATE_SIGNED, actorId());
		ContractDocument saved = documents.save(new ContractDocument(tenantId, employee.id(), template.getId(),
				request.parentContractId(), kind, request.effectiveFrom(), effectiveTo, file.id()));
		storage.bind(file.id(), tenantId, "CONTRACT", saved.getId());
		audit.record(tenantId, AuditEntityTypes.CONTRACT, saved.getId(), AuditActions.CREATED,
				Set.of("employeeId", "templateId", "kind", "effectiveFrom", "effectiveTo", "generatedFileId"));
		return mapper.toView(saved);
	}
	private UUID actorId() {
		try { return UUID.fromString(org.springframework.security.core.context.SecurityContextHolder.getContext()
				.getAuthentication().getName()); }
		catch (RuntimeException ex) { throw new AccessDeniedException("Cần đăng nhập"); }
	}
	@Transactional
	ContractView requestSignature(UUID tenantId, UUID id, UUID signerUserId) {
		scopes.requireCompany(ContractPermissions.CONTRACT_WRITE, tenantId);
		ContractDocument document = documents.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy hợp đồng"));
		if (!document.getStatus().equals("DRAFT")) throw new BusinessConflictException("Hợp đồng không ở trạng thái bản nháp");
		UUID requestId = signatures.request(tenantId, "CONTRACT", id, document.getGeneratedFileId(), signerUserId);
		document.pendingSignature(requestId);
		audit.record(tenantId, AuditEntityTypes.CONTRACT, id, AuditActions.SIGNATURE_REQUESTED, Set.of("signatureRequestId", "status"));
		notifications.notify(new NotificationCommand(
				tenantId, signerUserId, "SIGNATURE_REQUESTED",
				Map.of(), Map.of("path", "/contracts"), null,
				"contract:sign-req:" + requestId, null));
		return mapper.toView(document);
	}
	/** Kích hoạt hợp đồng ký tay khi tenant chưa cấu hình nhà cung cấp ký số: Nháp → Đã ký, không qua yêu cầu ký số. */
	@Transactional
	ContractView activateManually(UUID tenantId, UUID id) {
		scopes.requireCompany(ContractPermissions.CONTRACT_WRITE, tenantId);
		ContractDocument document = documents.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy hợp đồng"));
		if (!document.getStatus().equals("DRAFT")) throw new BusinessConflictException("Hợp đồng không ở trạng thái bản nháp");
		document.signedManually();
		audit.record(tenantId, AuditEntityTypes.CONTRACT, id, AuditActions.SIGNED, Set.of("status", "signedFileId"));
		return mapper.toView(document);
	}
	@ApplicationModuleListener
	void signatureFinished(SignatureFinished event) {
		if (!event.documentType().equals("CONTRACT")) return;
		ContractDocument document = documents.findByIdAndTenantId(event.documentId(), event.tenantId())
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy hợp đồng khi nhận kết quả ký"));
		if (!document.getStatus().equals("PENDING_SIGNATURE")
				|| !event.requestId().equals(document.getSignatureRequestId()))
			throw new BusinessConflictException("Kết quả ký không khớp yêu cầu hiện tại");
		document.signed(event.signedFileId());
		audit.record(event.tenantId(), AuditEntityTypes.CONTRACT, document.getId(), AuditActions.SIGNED, Set.of("status", "signedFileId"));
		UUID employeeUserId = users.usersOfEmployees(List.of(document.getEmployeeId())).get(document.getEmployeeId());
		if (employeeUserId != null) {
			notifications.notify(new NotificationCommand(
					event.tenantId(), employeeUserId, "CONTRACT_SIGNED",
					Map.of(), Map.of("path", "/contracts"), null,
					"contract:signed:" + document.getId(), null));
		}
	}
	@Transactional(readOnly = true)
	ContractView get(UUID tenantId, UUID id) {
		ContractDocument document = documents.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy hợp đồng"));
		if (!policy.canRead(tenantId, id)) throw new AccessDeniedException("Không được xem hợp đồng");
		return mapper.toView(document);
	}
	@Transactional(readOnly = true)
	List<ContractView> byEmployee(UUID tenantId, UUID employeeId) {
		return documents.findByTenantIdAndEmployeeIdOrderByCreatedAtDesc(tenantId, employeeId).stream()
				.filter(document -> policy.canRead(tenantId, document.getId())).map(mapper::toView).toList();
	}
	@Transactional(readOnly = true)
	List<AlertView> alerts(UUID tenantId) {
		scopes.requireCompany(ContractPermissions.CONTRACT_READ, tenantId);
		return alerts.findByTenantIdOrderByDueOnAsc(tenantId).stream().map(mapper::toView).toList();
	}
	@Scheduled(cron = "0 0 6 * * *", zone = "Asia/Ho_Chi_Minh")
	@Transactional
	public void scanExpiry() {
		LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
		for (UUID tenantId : jdbc.query("SELECT id FROM tenants", (rs, n) -> rs.getObject(1, UUID.class))) {
			int days = settings.getTenantSetting(tenantId, ContractSettings.EXPIRY_WARNING_DAYS);
			if (days < 0 || days > 3650) continue;
			for (ContractDocument document : documents.findByTenantIdAndStatusInAndEffectiveToBetween(
					tenantId, List.of("DRAFT", "PENDING_SIGNATURE", "SIGNED"), today, today.plusDays(days))) {
				if (!alerts.existsByContractIdAndDueOn(document.getId(), document.getEffectiveTo()))
					alerts.save(new ContractExpiryAlert(tenantId, document.getId(), document.getEffectiveTo()));
			}
		}
	}
}
