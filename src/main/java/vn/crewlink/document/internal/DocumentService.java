package vn.crewlink.document.internal;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.document.DocumentPermissions;
import vn.crewlink.document.DocumentSettings;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.platform.SettingService;
import vn.crewlink.storage.FileCategory;
import vn.crewlink.storage.StorageService;

@Service
class DocumentService {
	static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	static final Duration DOWNLOAD_TTL = Duration.ofMinutes(5);
	/** Mốc nhắc trước hạn, từ gần đến xa; mỗi mốc chỉ nhắc một lần cho mỗi tài liệu. */
	static final int[] REMINDER_DAYS = { 7, 30, 60 };
	/** Bộ nhóm mặc định (mỗi công ty tự chỉnh sau khi tạo): mã, tên. */
	static final List<String[]> DEFAULT_GROUPS = List.of(
			new String[] { "LEGAL", "Hồ sơ pháp lý" }, new String[] { "MEMBERS", "Thành viên - vốn góp" },
			new String[] { "BOARD", "Hội đồng thành viên" }, new String[] { "CHAIRMAN", "Chủ tịch HĐTV" },
			new String[] { "AUDITOR", "Kiểm soát viên / Ban kiểm soát" }, new String[] { "HR", "Ban điều hành - Nhân sự" },
			new String[] { "AUTHORIZATION", "Phân quyền - Ủy quyền - Phê duyệt" }, new String[] { "CONTRACTS", "Hợp đồng - Giao dịch" },
			new String[] { "FINANCE", "Tài chính - Kế toán - Thuế" }, new String[] { "RELATED_PARTY", "Giao dịch liên quan - Chủ sở hữu hưởng lợi" },
			new String[] { "IP_COMPLIANCE", "Sở hữu trí tuệ - Dữ liệu - Compliance" }, new String[] { "TEMPLATES", "Biểu mẫu - Quy trình" });

	private final DocumentGroupRepository groups;
	private final CompanyDocumentRepository documents;
	private final CompanyDocumentFileRepository files;
	private final DataScopeService scopes;
	private final StorageService storage;
	private final DocumentRecordPolicy policy;
	private final AuditTrail audit;
	private final JdbcTemplate jdbc;
	private final SettingService settings;
	private final NotificationService notifications;
	private final UserDirectory users;

	DocumentService(DocumentGroupRepository groups, CompanyDocumentRepository documents, CompanyDocumentFileRepository files,
			DataScopeService scopes, StorageService storage, DocumentRecordPolicy policy, AuditTrail audit, JdbcTemplate jdbc,
			SettingService settings, NotificationService notifications, UserDirectory users) {
		this.groups = groups; this.documents = documents; this.files = files; this.scopes = scopes; this.storage = storage;
		this.policy = policy; this.audit = audit; this.jdbc = jdbc; this.settings = settings; this.notifications = notifications; this.users = users;
	}

	// ---- nhóm ----
	@Transactional(readOnly = true)
	List<GroupView> groups(UUID tenantId) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_READ, tenantId);
		return groups.findByTenantIdOrderBySortOrderAscCodeAsc(tenantId).stream().map(DocumentService::view).toList();
	}

	@Transactional
	GroupView createGroup(UUID tenantId, GroupRequest request) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_MANAGE, tenantId);
		if (groups.existsByTenantIdAndCode(tenantId, request.code())) throw new BusinessConflictException("Mã nhóm đã tồn tại");
		if (request.parentId() != null) groups.findByIdAndTenantId(request.parentId(), tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhóm cha"));
		DocumentGroup saved = groups.save(new DocumentGroup(tenantId, request.code(), request.name(), request.sortOrder() == null ? 0 : request.sortOrder(), request.parentId()));
		audit.record(tenantId, AuditEntityTypes.DOCUMENT_GROUP, saved.getId(), AuditActions.CREATED, Set.of("code", "name", "parentId"));
		return view(saved);
	}

	/** Tạo bộ nhóm mặc định cho công ty; bỏ qua nhóm đã có mã trùng nên gọi lại an toàn. */
	@Transactional
	List<GroupView> seedDefaultGroups(UUID tenantId) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_MANAGE, tenantId);
		int order = 10;
		for (String[] g : DEFAULT_GROUPS) {
			if (!groups.existsByTenantIdAndCode(tenantId, g[0])) {
				DocumentGroup saved = groups.save(new DocumentGroup(tenantId, g[0], g[1], order, null));
				audit.record(tenantId, AuditEntityTypes.DOCUMENT_GROUP, saved.getId(), AuditActions.CREATED, Set.of("code", "name"));
			}
			order += 10;
		}
		return groups.findByTenantIdOrderBySortOrderAscCodeAsc(tenantId).stream().map(DocumentService::view).toList();
	}

	// ---- tài liệu ----
	@Transactional(readOnly = true)
	List<DocumentView> list(UUID tenantId, UUID groupId, String status, Integer expiringWithinDays) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_READ, tenantId);
		boolean manage = canManage(tenantId);
		LocalDate today = LocalDate.now(ZONE);
		List<CompanyDocument> rows = documents.findByTenantIdOrderByUpdatedAtDesc(tenantId).stream()
				.filter(d -> manage || !d.isConfidential())
				.filter(d -> groupId == null || groupId.equals(d.getGroupId()))
				.filter(d -> status == null || status.equals(d.getStatus()))
				.filter(d -> expiringWithinDays == null || (CompanyDocument.ACTIVE.equals(d.getStatus()) && d.getEffectiveTo() != null
						&& !d.getEffectiveTo().isBefore(today) && !d.getEffectiveTo().isAfter(today.plusDays(expiringWithinDays))))
				.toList();
		Map<UUID, CompanyDocumentFile> latest = latestFiles(rows.stream().map(CompanyDocument::getId).toList());
		return rows.stream().map(d -> view(d, latest.get(d.getId()))).toList();
	}

	@Transactional(readOnly = true)
	DocumentDetailView get(UUID tenantId, UUID id) {
		CompanyDocument document = requireReadable(tenantId, id);
		List<FileVersionView> versions = files.findByDocumentIdOrderByVersionNoDesc(id).stream().map(DocumentService::view).toList();
		return new DocumentDetailView(view(document, versions.isEmpty() ? null : files.findByDocumentIdOrderByVersionNoDesc(id).getFirst()), versions);
	}

	@Transactional
	DocumentView create(UUID tenantId, DocumentRequest request) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_MANAGE, tenantId);
		groups.findByIdAndTenantId(request.groupId(), tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhóm hồ sơ"));
		CompanyDocument saved = documents.save(new CompanyDocument(tenantId, request.groupId(), request.title(), request.docType(), request.ownerUserId(),
				request.effectiveFrom(), request.effectiveTo(), null, request.confidential()));
		audit.record(tenantId, AuditEntityTypes.COMPANY_DOCUMENT, saved.getId(), AuditActions.CREATED, Set.of("groupId", "title", "docType", "ownerUserId", "effectiveFrom", "effectiveTo", "confidential"));
		return view(saved, null);
	}

	@Transactional
	DocumentView update(UUID tenantId, UUID id, DocumentRequest request) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_MANAGE, tenantId);
		CompanyDocument document = documents.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
		if (!document.getGroupId().equals(request.groupId())) throw new BusinessConflictException("Không đổi nhóm của tài liệu đã tạo");
		document.update(request.title(), request.docType(), request.ownerUserId(), request.effectiveFrom(), request.effectiveTo(), request.confidential());
		audit.record(tenantId, AuditEntityTypes.COMPANY_DOCUMENT, id, AuditActions.UPDATED, Set.of("title", "docType", "ownerUserId", "effectiveFrom", "effectiveTo", "confidential"));
		return view(document, latestFiles(List.of(id)).get(id));
	}

	@Transactional
	FileVersionView addFile(UUID tenantId, UUID id, MultipartFile file) throws IOException {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_MANAGE, tenantId);
		CompanyDocument document = documents.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
		document.addFileAllowed();
		if (file == null || file.isEmpty()) throw new IllegalArgumentException("Tệp rỗng");
		String name = file.getOriginalFilename() == null || file.getOriginalFilename().isBlank() ? "tai-lieu" : file.getOriginalFilename();
		var stored = storage.storeForRecord(tenantId, name, file.getContentType(), file.getInputStream(), FileCategory.DOCUMENT,
				DocumentRecordPolicy.MODULE, id, actorId());
		int next = files.findByDocumentIdOrderByVersionNoDesc(id).stream().findFirst().map(f -> f.getVersionNo() + 1).orElse(1);
		CompanyDocumentFile saved = files.save(new CompanyDocumentFile(id, stored.id(), next, name, actorId()));
		audit.record(tenantId, AuditEntityTypes.COMPANY_DOCUMENT, id, AuditActions.VERSION_ADDED, Set.of("fileId", "versionNo"));
		return view(saved);
	}

	@Transactional
	DocumentView activate(UUID tenantId, UUID id) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_MANAGE, tenantId);
		CompanyDocument document = documents.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
		document.activate(!files.findByDocumentIdOrderByVersionNoDesc(id).isEmpty(), LocalDate.now(ZONE));
		if (document.getSupersedesId() != null) {
			CompanyDocument old = documents.findByIdAndTenantId(document.getSupersedesId(), tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu bị thay thế"));
			old.superseded();
			audit.record(tenantId, AuditEntityTypes.COMPANY_DOCUMENT, old.getId(), AuditActions.UPDATED, Set.of("status"));
		}
		audit.record(tenantId, AuditEntityTypes.COMPANY_DOCUMENT, id, AuditActions.UPDATED, Set.of("status"));
		return view(document, latestFiles(List.of(id)).get(id));
	}

	/** Tạo bản nháp thay thế một tài liệu đang hiệu lực; tài liệu cũ chỉ chuyển SUPERSEDED khi bản mới được kích hoạt. */
	@Transactional
	DocumentView supersede(UUID tenantId, UUID id, SupersedeRequest request) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_MANAGE, tenantId);
		CompanyDocument old = documents.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
		if (!CompanyDocument.ACTIVE.equals(old.getStatus())) throw new BusinessConflictException("Chỉ thay thế được tài liệu đang hiệu lực");
		CompanyDocument saved = documents.save(new CompanyDocument(tenantId, old.getGroupId(), request.title(),
				request.docType() == null ? old.getDocType() : request.docType(), request.ownerUserId() == null ? old.getOwnerUserId() : request.ownerUserId(),
				request.effectiveFrom(), request.effectiveTo(), old.getId(), request.confidential() == null ? old.isConfidential() : request.confidential()));
		audit.record(tenantId, AuditEntityTypes.COMPANY_DOCUMENT, saved.getId(), AuditActions.CREATED, Set.of("supersedesId", "title", "effectiveFrom", "effectiveTo"));
		return view(saved, null);
	}

	/** URL tải có chữ ký, ngắn hạn; mỗi lần cấp URL đều ghi audit để biết ai đã lấy tài liệu. */
	@Transactional
	DownloadView downloadUrl(UUID tenantId, UUID id, UUID fileId) {
		requireReadable(tenantId, id);
		files.findByDocumentIdAndFileId(id, fileId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tệp của tài liệu"));
		audit.record(tenantId, AuditEntityTypes.COMPANY_DOCUMENT, id, AuditActions.DOWNLOADED, Set.of("fileId"));
		return new DownloadView(storage.generateSignedUrl(fileId, DOWNLOAD_TTL), DOWNLOAD_TTL.toSeconds());
	}

	// ---- vòng đời và nhắc hạn ----
	@Scheduled(cron = "0 30 6 * * *", zone = "Asia/Ho_Chi_Minh")
	public void dailyMaintenance() { runMaintenance(LocalDate.now(ZONE)); }

	@Transactional
	void runMaintenance(LocalDate today) {
		for (UUID tenantId : jdbc.query("SELECT id FROM tenants", (rs, n) -> rs.getObject(1, UUID.class))) {
			jdbc.update("UPDATE company_documents SET status = 'EXPIRED', updated_at = now() WHERE tenant_id = ? AND status = 'ACTIVE' AND effective_to < ?", tenantId, today);
			int days = settings.getTenantSetting(tenantId, DocumentSettings.ARCHIVE_AFTER_DAYS);
			if (days >= 0 && days <= 3650)
				jdbc.update("UPDATE company_documents SET status = 'ARCHIVED', updated_at = now() WHERE tenant_id = ? AND status IN ('EXPIRED', 'SUPERSEDED') AND updated_at < now() - make_interval(days => ?)", tenantId, days);
			remind(tenantId, today);
		}
	}

	private void remind(UUID tenantId, LocalDate today) {
		var due = jdbc.query("SELECT id, title, owner_user_id, effective_to FROM company_documents WHERE tenant_id = ? AND status = 'ACTIVE' AND effective_to BETWEEN ? AND ?",
				(rs, n) -> new Object[] { rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class), rs.getObject(4, LocalDate.class) },
				tenantId, today, today.plusDays(REMINDER_DAYS[REMINDER_DAYS.length - 1]));
		if (due.isEmpty()) return;
		List<UUID> managers = users.usersWithPermission(tenantId, DocumentPermissions.DOCUMENT_MANAGE);
		for (Object[] row : due) {
			UUID docId = (UUID) row[0]; String title = (String) row[1]; UUID owner = (UUID) row[2];
			long daysLeft = java.time.temporal.ChronoUnit.DAYS.between(today, (LocalDate) row[3]);
			int bucket = reminderBucket(daysLeft);
			if (jdbc.update("INSERT INTO document_reminders (document_id, days_before) VALUES (?, ?) ON CONFLICT DO NOTHING", docId, bucket) != 1) continue;
			Set<UUID> recipients = new HashSet<>(managers);
			if (owner != null) recipients.add(owner);
			for (UUID user : recipients)
				notifications.notify(new NotificationCommand(tenantId, user, "DOCUMENT_EXPIRING", Map.of("title", title, "daysLeft", String.valueOf(daysLeft)),
						Map.of("path", "/documents"), null, "document:expiring:" + docId + ":" + bucket + ":" + user, null));
		}
	}

	/** Mốc nhắc nhỏ nhất còn bao trùm số ngày còn lại: còn 5 ngày → 7, còn 20 → 30, còn 45 → 60. */
	static int reminderBucket(long daysLeft) {
		for (int d : REMINDER_DAYS) if (daysLeft <= d) return d;
		return REMINDER_DAYS[REMINDER_DAYS.length - 1];
	}

	// ---- nội bộ ----
	private CompanyDocument requireReadable(UUID tenantId, UUID id) {
		scopes.requireCompany(DocumentPermissions.DOCUMENT_READ, tenantId);
		CompanyDocument document = documents.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài liệu"));
		if (!policy.canRead(tenantId, id)) throw new AccessDeniedException("Không được xem tài liệu này");
		return document;
	}
	private boolean canManage(UUID tenantId) {
		return scopes.grants(DocumentPermissions.DOCUMENT_MANAGE).stream().anyMatch(g -> g.type().equals("COMPANY") && (g.scopeId() == null || tenantId.equals(g.scopeId())));
	}
	private Map<UUID, CompanyDocumentFile> latestFiles(List<UUID> ids) {
		Map<UUID, CompanyDocumentFile> out = new LinkedHashMap<>();
		if (ids.isEmpty()) return out;
		for (CompanyDocumentFile f : files.findByDocumentIdInOrderByVersionNoDesc(ids)) out.putIfAbsent(f.getDocumentId(), f);
		return out;
	}
	private UUID actorId() {
		try { return UUID.fromString(SecurityContextHolder.getContext().getAuthentication().getName()); }
		catch (RuntimeException ex) { throw new AccessDeniedException("Cần đăng nhập"); }
	}
	private static GroupView view(DocumentGroup g) { return new GroupView(g.getId(), g.getCode(), g.getName(), g.getSortOrder(), g.getParentId()); }
	private static FileVersionView view(CompanyDocumentFile f) { return new FileVersionView(f.getId(), f.getFileId(), f.getVersionNo(), f.getFilename(), f.getUploadedBy(), f.getCreatedAt()); }
	private static DocumentView view(CompanyDocument d, CompanyDocumentFile latest) {
		return new DocumentView(d.getId(), d.getGroupId(), d.getTitle(), d.getDocType(), d.getOwnerUserId(), d.getStatus(), d.getEffectiveFrom(), d.getEffectiveTo(),
				d.getSupersedesId(), d.isConfidential(), latest == null ? null : view(latest), d.getUpdatedAt());
	}
}
