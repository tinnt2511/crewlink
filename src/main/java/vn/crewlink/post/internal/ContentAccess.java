package vn.crewlink.post.internal;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.post.PostPermissions;

/**
 * Nội dung là của từng công ty: {@code @PreAuthorize} chỉ biết người dùng có permission, còn ở đây chặn đọc/ghi
 * nội dung của công ty khác và lọc theo phạm vi hiển thị. Thành viên là người có phạm vi COMPANY trên tenant hoặc là
 * nhân viên của tenant — role EMPLOYEE thường được gán phạm vi hẹp nhưng vẫn phải thấy bảng tin công ty mình.
 */
@Component
class ContentAccess {
	/** Chặn vòng lặp nếu dữ liệu cây tổ chức bị sai (đơn vị là cha của chính nó qua nhiều cấp). */
	private static final int MAX_UNIT_DEPTH = 32;

	private final DataScopeService scopes;
	private final UserDirectory users;
	private final EmployeeQuery employees;
	private final OrganizationQuery organization;
	ContentAccess(DataScopeService scopes, UserDirectory users, EmployeeQuery employees, OrganizationQuery organization) {
		this.scopes = scopes; this.users = users; this.employees = employees; this.organization = organization;
	}

	/**
	 * Người đang xem: {@code groups} là đơn vị hiện tại và mọi đơn vị cha (bài của phòng hiện cho cả các tổ bên
	 * dưới); {@code moderator} thấy được bài PRIVATE/GROUP của người khác khi mở trực tiếp (ADR-002).
	 */
	record Viewer(UUID userId, Set<UUID> groups, boolean moderator) {
		boolean canSee(Visibility visibility, UUID groupId, UUID authorId) {
			if (authorId.equals(userId) || moderator) return true;
			return switch (visibility) {
				case COMPANY -> true;
				case GROUP -> groups.contains(groupId);
				case PRIVATE -> false;
			};
		}
	}

	Viewer viewer(String permission, String moderatePermission, UUID tenantId) {
		UUID me = member(permission, tenantId);
		return new Viewer(me, groupsOf(me), hasCompanyGrant(moderatePermission, tenantId));
	}

	UUID member(String permission, UUID tenantId) {
		UUID me = currentUser().orElseThrow(() -> new AccessDeniedException("Chưa đăng nhập"));
		if (!isMember(me, permission, tenantId)) throw new AccessDeniedException("Không thuộc công ty của bảng tin");
		return me;
	}

	boolean isMember(UUID me, String permission, UUID tenantId) {
		var grants = scopes.grants(permission);
		if (grants.isEmpty()) return false;
		if (grants.stream().anyMatch(g -> coversCompany(g, tenantId))) return true;
		var profile = users.profiles(Set.of(me)).get(me);
		return profile != null && tenantId.equals(profile.tenantId());
	}

	/** Quyền kiểm duyệt/quản lý chỉ tính khi được gán ở phạm vi COMPANY của chính công ty đó. */
	boolean hasCompanyGrant(String permission, UUID tenantId) {
		return scopes.grants(permission).stream().anyMatch(g -> coversCompany(g, tenantId));
	}

	void requireCompany(String permission, UUID tenantId) { scopes.requireCompany(permission, tenantId); }

	Optional<UUID> currentUser() {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()) return Optional.empty();
		try { return Optional.of(UUID.fromString(authentication.getName())); }
		catch (IllegalArgumentException ex) { return Optional.empty(); }
	}

	UUID requireCurrentUser() {
		return currentUser().orElseThrow(() -> new AccessDeniedException("Chưa đăng nhập"));
	}

	Set<UUID> groupsOf(UUID userId) {
		UUID employee = users.employeesOfUsers(Set.of(userId)).get(userId);
		if (employee == null) return Set.of();
		LocalDate today = LocalDate.now();
		UUID unit = employees.findAssignmentAt(employee, today).map(EmployeeQuery.Assignment::orgUnitId).orElse(null);
		Set<UUID> result = new LinkedHashSet<>();
		while (unit != null && result.size() < MAX_UNIT_DEPTH && result.add(unit)) {
			unit = organization.parentAt(unit, today).orElse(null);
		}
		return result;
	}

	/**
	 * Visibility GROUP phải kèm groupId là đơn vị của chính công ty; người đăng phải thuộc đơn vị đó (hoặc là người
	 * kiểm duyệt) để không ai đăng vào nhóm mình không ở.
	 */
	void validateTarget(UUID tenantId, Visibility visibility, UUID groupId, Viewer viewer) {
		if (visibility != Visibility.GROUP) {
			if (groupId != null) throw new IllegalArgumentException("Chỉ visibility GROUP mới kèm groupId");
			return;
		}
		if (groupId == null) throw new IllegalArgumentException("Visibility GROUP bắt buộc có groupId");
		// Không dùng tenantOfUnit: nó ném lỗi qua proxy @Transactional và làm rollback cả transaction đang đăng bài.
		if (!organization.orgUnitIds(tenantId).contains(groupId)) throw new IllegalArgumentException("groupId không phải đơn vị của công ty");
		if (!viewer.moderator() && !viewer.groups().contains(groupId)) {
			throw new AccessDeniedException("Chỉ thành viên đơn vị mới đăng được vào nhóm này");
		}
	}

	/**
	 * Bài bị ẩn chỉ tác giả và người kiểm duyệt thấy; còn lại theo visibility. Đặt ở đây (không ở PostService) để
	 * policy tệp dùng được mà không tạo vòng phụ thuộc PostService → StorageService → policy → PostService.
	 */
	boolean canRead(Viewer viewer, Post post) {
		return viewer.canSee(post.getVisibility(), post.getGroupId(), post.getAuthorUserId())
				&& (post.isPublished() || post.isAuthor(viewer.userId()) || viewer.moderator());
	}

	/**
	 * Bản nháp/bị từ chối chỉ tác giả và người quản lý blog thấy; bài chờ duyệt thêm người duyệt; bài đã xuất bản/lưu
	 * trữ thì mọi thành viên công ty đều thấy — cả COMPANY lẫn PUBLIC, vì PUBLIC chỉ mở rộng thêm cho người ngoài.
	 */
	boolean canRead(Viewer viewer, Blog blog) {
		if (blog.isAuthor(viewer.userId()) || viewer.moderator()) return true;
		return switch (blog.getStatus()) {
			case PUBLISHED, ARCHIVED -> true;
			case PENDING_REVIEW -> hasCompanyGrant(PostPermissions.BLOG_REVIEW, blog.getTenantId());
			default -> false;
		};
	}

	private static boolean coversCompany(DataScopeService.Grant grant, UUID tenantId) {
		return grant.type().equals("COMPANY") && (grant.scopeId() == null || grant.scopeId().equals(tenantId));
	}
}
