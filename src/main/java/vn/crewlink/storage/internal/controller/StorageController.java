package vn.crewlink.storage.internal.controller;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.crewlink.storage.FileAccessType;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;
import vn.crewlink.storage.StoredFileResponse;
import static vn.crewlink.storage.StoragePermissions.STORAGE_READ;
import static vn.crewlink.storage.StoragePermissions.STORAGE_WRITE;

@RestController
@RequestMapping("/api/storage/files")
@Tag(name = "Storage & Media", description = "Quản lý tệp tin, tải lên, xem và tải tài liệu có chữ ký bảo mật")
public class StorageController {
	record BindFileRequest(@NotNull UUID tenantId, @NotBlank String ownerModule, @NotNull UUID ownerRecordId) {}

	private final StorageService storageService;

	public StorageController(StorageService storageService) {
		this.storageService = storageService;
	}

	@PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + STORAGE_WRITE + "')")
	@Operation(summary = "Tải lên tệp tin (Ảnh, Tài liệu, Video)")
	public StoredFileResponse upload(
			@RequestParam("file") MultipartFile file,
			@RequestParam("tenantId") UUID tenantId,
			@RequestParam(value = "category", defaultValue = "DOCUMENT") FileCategory category,
			@RequestParam(value = "accessType", defaultValue = "PUBLIC_READ") FileAccessType accessType,
			@AuthenticationPrincipal Jwt jwt
	) throws IOException {
		UUID userId = (jwt != null && jwt.getSubject() != null) ? UUID.fromString(jwt.getSubject()) : null;

		return storageService.store(
				tenantId,
				file.getOriginalFilename(),
				file.getContentType(),
				file.getInputStream(),
				file.getSize(),
				category,
				accessType,
				userId
		);
	}

	@PostMapping("/{fileId}/binding")
	@ResponseStatus(HttpStatus.OK)
	@PreAuthorize("hasAuthority('" + STORAGE_WRITE + "')")
	@Operation(summary = "Liên kết tệp với hồ sơ/module sở hữu")
	public StoredFileResponse bind(@PathVariable UUID fileId, @Valid @RequestBody BindFileRequest request) {
		storageService.bind(fileId, request.tenantId(), request.ownerModule(), request.ownerRecordId());
		return storageService.getFile(fileId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));
	}

	@GetMapping("/public/{fileId}")
	@Operation(summary = "Xem tệp tin công khai (Avatar, Logo, Hình ảnh)")
	public ResponseEntity<Resource> viewPublic(@PathVariable UUID fileId) {
		StoredFileResponse metadata = storageService.getFile(fileId)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));

		if (metadata.accessType() != FileAccessType.PUBLIC_READ) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This file requires authentication or a signed URL.");
		}

		Resource resource = storageService.loadAsResource(fileId);
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_TYPE, metadata.contentType())
				.header(HttpHeaders.CONTENT_DISPOSITION, inline(metadata.filename()))
				.body(resource);
	}

	@GetMapping("/public/{fileId}/thumbnail")
	@Operation(summary = "Xem ảnh thu nhỏ công khai (Thumbnail 150x150)")
	public ResponseEntity<Resource> viewThumbnail(@PathVariable UUID fileId) {
		StoredFileResponse metadata = storageService.getFile(fileId)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));

		if (metadata.accessType() != FileAccessType.PUBLIC_READ) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This thumbnail is not public. Please use authenticated or signed URL.");
		}

		Resource resource = storageService.loadThumbnailAsResource(fileId);
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_TYPE, "image/jpeg")
				.header(HttpHeaders.CONTENT_DISPOSITION, inline("thumb_" + metadata.filename()))
				.body(resource);
	}

	@GetMapping("/{fileId}")
	@PreAuthorize("hasAuthority('" + STORAGE_READ + "')")
	@Operation(summary = "Xem tệp tin nội bộ / yêu cầu xác thực (PROTECTED)")
	public ResponseEntity<Resource> viewProtected(@PathVariable UUID fileId) {
		storageService.requireRead(fileId);
		StoredFileResponse metadata = storageService.getFile(fileId)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));

		if (metadata.accessType() == FileAccessType.PRIVATE_SIGNED) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This file is private. Please use a signed URL.");
		}

		Resource resource = storageService.loadAsResource(fileId);
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_TYPE, metadata.contentType())
				.header(HttpHeaders.CONTENT_DISPOSITION, inline(metadata.filename()))
				.body(resource);
	}

	@GetMapping("/signed/{fileId}")
	@Operation(summary = "Xem hoặc tải tệp tin bảo mật thông qua chữ ký HMAC có thời hạn")
	public ResponseEntity<Resource> viewSigned(
			@PathVariable UUID fileId,
			@RequestParam("expires") long expires,
			@RequestParam("signature") String signature
	) {
		if (!storageService.verifySignedUrl(fileId, expires, signature)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid or expired signed URL");
		}

		StoredFileResponse metadata = storageService.getFile(fileId)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));

		Resource resource = storageService.loadAsResource(fileId);
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_TYPE, metadata.contentType())
				.header(HttpHeaders.CONTENT_DISPOSITION, inline(metadata.filename()))
				.body(resource);
	}

	@GetMapping("/{fileId}/signed-url")
	@PreAuthorize("hasAuthority('" + STORAGE_READ + "')")
	@Operation(summary = "Sinh link tải có chữ ký bảo mật cho tệp tin nhạy cảm")
	public Map<String, Object> getSignedUrl(
			@PathVariable UUID fileId,
			@RequestParam(value = "ttlMinutes", defaultValue = "60") int ttlMinutes
	) {
		String signedUrl = storageService.generateSignedUrl(fileId, Duration.ofMinutes(ttlMinutes));
		return Map.of("fileId", fileId, "signedUrl", signedUrl, "ttlMinutes", ttlMinutes);
	}

	/** inline + filename*=UTF-8'' để tên tiếng Việt hiển thị đúng. */
	static String inline(String filename) {
		return org.springframework.http.ContentDisposition.inline()
				.filename(filename, java.nio.charset.StandardCharsets.UTF_8).build().toString();
	}

	@DeleteMapping("/{fileId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + STORAGE_WRITE + "')")
	@Operation(summary = "Xóa tệp tin")
	public void delete(@PathVariable UUID fileId) {
		storageService.delete(fileId);
	}
}
