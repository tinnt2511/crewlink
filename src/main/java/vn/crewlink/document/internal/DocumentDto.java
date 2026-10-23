package vn.crewlink.document.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record GroupRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,50}") String code, @NotBlank @Size(max = 255) String name,
		Integer sortOrder, UUID parentId) {}
record GroupView(UUID id, String code, String name, int sortOrder, UUID parentId) {}
record DocumentRequest(@NotNull UUID groupId, @NotBlank @Size(max = 255) String title, @Size(max = 100) String docType,
		UUID ownerUserId, LocalDate effectiveFrom, LocalDate effectiveTo, boolean confidential) {}
record SupersedeRequest(@NotBlank @Size(max = 255) String title, @Size(max = 100) String docType, UUID ownerUserId,
		@NotNull LocalDate effectiveFrom, LocalDate effectiveTo, Boolean confidential) {}
record FileVersionView(UUID id, UUID fileId, int versionNo, String filename, UUID uploadedBy, Instant uploadedAt) {}
record DocumentView(UUID id, UUID groupId, String title, String docType, UUID ownerUserId, String status,
		LocalDate effectiveFrom, LocalDate effectiveTo, UUID supersedesId, boolean confidential,
		FileVersionView latestFile, Instant updatedAt) {}
record DocumentDetailView(DocumentView document, List<FileVersionView> files) {}
record DownloadView(String url, long expiresInSeconds) {}
