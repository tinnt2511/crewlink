package vn.crewlink.storage.internal.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.storage.FileAccessType;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;
import vn.crewlink.storage.StoredFileResponse;
import vn.crewlink.storage.internal.entity.StoredFile;
import vn.crewlink.storage.internal.entity.StoredFileRepository;
import vn.crewlink.storage.internal.processor.ImageCompressor;
import vn.crewlink.storage.internal.processor.MagicByteValidator;
import vn.crewlink.storage.internal.provider.StorageProvider;

@Service
public class DefaultStorageService implements StorageService {

	private static final Logger log = LoggerFactory.getLogger(DefaultStorageService.class);

	private final StorageProvider storageProvider;
	private final StoredFileRepository storedFileRepository;
	private final MagicByteValidator magicByteValidator;
	private final ImageCompressor imageCompressor;
	private final String jwtSecret;
	private final String baseUrl;

	public DefaultStorageService(
			StorageProvider storageProvider,
			StoredFileRepository storedFileRepository,
			MagicByteValidator magicByteValidator,
			ImageCompressor imageCompressor,
			@Value("${crewlink.jwt.secret:dev-only-change-me-0123456789abcdef0123456789abcdef}") String jwtSecret,
			@Value("${crewlink.storage.local.base-url:http://localhost:8088/api/storage/files}") String baseUrl
	) {
		this.storageProvider = storageProvider;
		this.storedFileRepository = storedFileRepository;
		this.magicByteValidator = magicByteValidator;
		this.imageCompressor = imageCompressor;
		this.jwtSecret = jwtSecret;
		this.baseUrl = baseUrl;
	}

	@Override
	@Transactional
	public StoredFileResponse store(
			UUID tenantId,
			String originalFilename,
			String declaredContentType,
			InputStream inputStream,
			long sizeBytes,
			FileCategory category,
			FileAccessType accessType,
			UUID uploadedBy
	) {
		byte[] fileBytes;
		try {
			fileBytes = inputStream.readAllBytes();
		}
		catch (IOException e) {
			throw new RuntimeException("Failed to read file input stream", e);
		}

		String actualContentType = magicByteValidator.detectContentType(
				new ByteArrayInputStream(fileBytes), declaredContentType, originalFilename);

		UUID fileId = UUID.randomUUID();
		String safeFilename = sanitizeFilename(originalFilename);
		String datePath = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM"));
		String objectKey = String.format("tenants/%s/%s/%s/%s_%s",
				tenantId, category.name().toLowerCase(), datePath, fileId, safeFilename);

		// Lưu file gốc
		storageProvider.write(objectKey, new ByteArrayInputStream(fileBytes), fileBytes.length, actualContentType);

		// Tạo thumbnail nếu là hình ảnh
		String thumbnailKey = null;
		if (imageCompressor.isImage(actualContentType)) {
			Optional<byte[]> thumbBytes = imageCompressor.createThumbnail(fileBytes, 150, 150);
			if (thumbBytes.isPresent()) {
				thumbnailKey = String.format("tenants/%s/%s/%s/%s_thumb.jpg",
						tenantId, category.name().toLowerCase(), datePath, fileId);
				storageProvider.write(thumbnailKey, new ByteArrayInputStream(thumbBytes.get()), thumbBytes.get().length, "image/jpeg");
			}
		}

		StoredFile storedFile = new StoredFile(
				tenantId,
				objectKey,
				safeFilename,
				actualContentType,
				fileBytes.length,
				accessType,
				category,
				thumbnailKey,
				storageProvider.getStorageType(),
				uploadedBy
		);

		StoredFile saved = storedFileRepository.save(storedFile);
		log.info("Successfully stored file [{}] with ID [{}] in tenant [{}]", safeFilename, saved.getId(), tenantId);

		return toResponse(saved);
	}

	@Override
	@Transactional(readOnly = true)
	public Resource loadAsResource(UUID fileId) {
		StoredFile file = storedFileRepository.findById(fileId)
				.orElseThrow(() -> new NoSuchElementException("File not found: " + fileId));
		return storageProvider.read(file.getObjectKey());
	}

	@Override
	@Transactional(readOnly = true)
	public Resource loadThumbnailAsResource(UUID fileId) {
		StoredFile file = storedFileRepository.findById(fileId)
				.orElseThrow(() -> new NoSuchElementException("File not found: " + fileId));

		if (file.getThumbnailKey() != null && storageProvider.exists(file.getThumbnailKey())) {
			return storageProvider.read(file.getThumbnailKey());
		}
		return storageProvider.read(file.getObjectKey());
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<StoredFileResponse> getFile(UUID fileId) {
		return storedFileRepository.findById(fileId).map(this::toResponse);
	}

	@Override
	public String generateSignedUrl(UUID fileId, Duration ttl) {
		long expiresAt = Instant.now().plus(ttl).getEpochSecond();
		String signature = calculateHmacSignature(fileId, expiresAt);
		return String.format("%s/signed/%s?expires=%d&signature=%s", baseUrl, fileId, expiresAt, signature);
	}

	@Override
	public boolean verifySignedUrl(UUID fileId, long expiresAt, String signature) {
		if (Instant.now().getEpochSecond() > expiresAt) {
			return false; // Hết hạn
		}
		String expectedSignature = calculateHmacSignature(fileId, expiresAt);
		return MessageDigest.isEqual(
				expectedSignature.getBytes(StandardCharsets.UTF_8),
				signature.getBytes(StandardCharsets.UTF_8)
		);
	}

	@Override
	@Transactional
	public void delete(UUID fileId) {
		StoredFile file = storedFileRepository.findById(fileId)
				.orElseThrow(() -> new NoSuchElementException("File not found: " + fileId));

		storageProvider.delete(file.getObjectKey());
		if (file.getThumbnailKey() != null) {
			storageProvider.delete(file.getThumbnailKey());
		}

		storedFileRepository.delete(file);
		log.info("Deleted stored file [{}] with ID [{}]", file.getFilename(), fileId);
	}

	private String calculateHmacSignature(UUID fileId, long expiresAt) {
		try {
			String data = fileId.toString() + ":" + expiresAt;
			Mac hmac = Mac.getInstance("HmacSHA256");
			SecretKeySpec secretKey = new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
			hmac.init(secretKey);
			byte[] hash = hmac.doFinal(data.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		}
		catch (Exception e) {
			throw new RuntimeException("Failed to calculate HMAC signature", e);
		}
	}

	private String sanitizeFilename(String filename) {
		if (filename == null || filename.isBlank()) {
			return "unnamed_file";
		}
		return filename.replaceAll("[^a-zA-Z0-9._-]", "_");
	}

	private StoredFileResponse toResponse(StoredFile file) {
		String publicUrl = (file.getAccessType() == FileAccessType.PUBLIC_READ)
				? String.format("%s/public/%s", baseUrl, file.getId())
				: generateSignedUrl(file.getId(), Duration.ofHours(1));

		String thumbnailUrl = (file.getThumbnailKey() != null)
				? String.format("%s/public/%s/thumbnail", baseUrl, file.getId())
				: null;

		return new StoredFileResponse(
				file.getId(),
				file.getTenantId(),
				file.getFilename(),
				file.getContentType(),
				file.getSizeBytes(),
				file.getAccessType(),
				file.getCategory(),
				publicUrl,
				thumbnailUrl,
				file.getCreatedAt()
		);
	}
}
