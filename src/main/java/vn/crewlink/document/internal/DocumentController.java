package vn.crewlink.document.internal;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import static vn.crewlink.document.DocumentPermissions.DOCUMENT_MANAGE;
import static vn.crewlink.document.DocumentPermissions.DOCUMENT_READ;

@RestController
@RequestMapping("/api/documents/tenants/{tenantId}")
class DocumentController {
	private final DocumentService service;
	DocumentController(DocumentService service) { this.service = service; }

	@GetMapping("/groups")
	@PreAuthorize("hasAuthority('" + DOCUMENT_READ + "')")
	List<GroupView> groups(@PathVariable UUID tenantId) { return service.groups(tenantId); }

	@PostMapping("/groups")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + DOCUMENT_MANAGE + "')")
	GroupView createGroup(@PathVariable UUID tenantId, @Valid @RequestBody GroupRequest request) { return service.createGroup(tenantId, request); }

	/** Tạo bộ nhóm mặc định (12 nhóm); gọi lại an toàn. */
	@PostMapping("/groups/defaults")
	@PreAuthorize("hasAuthority('" + DOCUMENT_MANAGE + "')")
	List<GroupView> seedDefaults(@PathVariable UUID tenantId) { return service.seedDefaultGroups(tenantId); }

	@GetMapping("/documents")
	@PreAuthorize("hasAuthority('" + DOCUMENT_READ + "')")
	List<DocumentView> list(@PathVariable UUID tenantId, @RequestParam(required = false) UUID groupId, @RequestParam(required = false) String status,
			@RequestParam(required = false) Integer expiringWithinDays) { return service.list(tenantId, groupId, status, expiringWithinDays); }

	@GetMapping("/documents/{id}")
	@PreAuthorize("hasAuthority('" + DOCUMENT_READ + "')")
	DocumentDetailView get(@PathVariable UUID tenantId, @PathVariable UUID id) { return service.get(tenantId, id); }

	@PostMapping("/documents")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + DOCUMENT_MANAGE + "')")
	DocumentView create(@PathVariable UUID tenantId, @Valid @RequestBody DocumentRequest request) { return service.create(tenantId, request); }

	@PutMapping("/documents/{id}")
	@PreAuthorize("hasAuthority('" + DOCUMENT_MANAGE + "')")
	DocumentView update(@PathVariable UUID tenantId, @PathVariable UUID id, @Valid @RequestBody DocumentRequest request) { return service.update(tenantId, id, request); }

	@PostMapping(value = "/documents/{id}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + DOCUMENT_MANAGE + "')")
	FileVersionView addFile(@PathVariable UUID tenantId, @PathVariable UUID id, @RequestParam("file") MultipartFile file) throws IOException { return service.addFile(tenantId, id, file); }

	@PostMapping("/documents/{id}/activate")
	@PreAuthorize("hasAuthority('" + DOCUMENT_MANAGE + "')")
	DocumentView activate(@PathVariable UUID tenantId, @PathVariable UUID id) { return service.activate(tenantId, id); }

	@PostMapping("/documents/{id}/supersede")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + DOCUMENT_MANAGE + "')")
	DocumentView supersede(@PathVariable UUID tenantId, @PathVariable UUID id, @Valid @RequestBody SupersedeRequest request) { return service.supersede(tenantId, id, request); }

	@GetMapping("/documents/{id}/files/{fileId}/url")
	@PreAuthorize("hasAuthority('" + DOCUMENT_READ + "')")
	DownloadView downloadUrl(@PathVariable UUID tenantId, @PathVariable UUID id, @PathVariable UUID fileId) { return service.downloadUrl(tenantId, id, fileId); }
}
