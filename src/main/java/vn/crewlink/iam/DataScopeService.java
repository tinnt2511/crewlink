package vn.crewlink.iam;

import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Scope luôn lấy lại từ DB để việc thu hồi quyền có hiệu lực với JWT còn sống. */
@Service
public class DataScopeService {
	public record Grant(String type, UUID scopeId, UUID employeeId) {}
	/** Khoảng tối đa một lần hỏi phạm vi theo cây tổ chức; khoảng dài hơn được tách thành nhiều lần. */
	private static final int WINDOW_DAYS = 366;
	private final JdbcTemplate jdbc;
	private final ManagedEmployees managed;

	public DataScopeService(JdbcTemplate jdbc, ManagedEmployees managed) { this.jdbc = jdbc; this.managed = managed; }

	/**
	 * Nhân viên mà người đăng nhập được thao tác với một permission trong khoảng ngày: toàn bộ (COMPANY), chính mình (SELF)
	 * và cây tổ chức đang quản lý (grant ORG_UNIT, tính bằng đồ thị theo ngày). Chỉ hỏi đồ thị khi thật sự có grant ORG_UNIT.
	 *
	 * @throws ScopeUnavailableException khi cần đồ thị mà không dùng được — không cấp quyền rộng hơn
	 */
	public Visible visible(String permission, UUID tenantId, LocalDate from, LocalDate to) {
		List<Grant> grants = grants(permission);
		if (grants.stream().anyMatch(g -> isCompany(g, tenantId))) return new Visible(true, Set.of());
		Set<UUID> ids = new HashSet<>(self(grants));
		ids.addAll(managedBy(grants, tenantId, from, to));
		return new Visible(false, Set.copyOf(ids));
	}

	/** Một nhân viên: COMPANY/SELF trả lời ngay, không hỏi đồ thị (nên Neo4j lỗi không ảnh hưởng dữ liệu của chính mình). */
	public boolean canAccess(String permission, UUID tenantId, UUID employeeId, LocalDate from, LocalDate to) {
		List<Grant> grants = grants(permission);
		if (grants.stream().anyMatch(g -> isCompany(g, tenantId)) || self(grants).contains(employeeId)) return true;
		return managedBy(grants, tenantId, from, to).contains(employeeId);
	}

	private static Set<UUID> self(List<Grant> grants) {
		Set<UUID> ids = new HashSet<>();
		for (Grant g : grants) if (g.type().equals("SELF") && g.employeeId() != null) ids.add(g.employeeId());
		return ids;
	}

	private Set<UUID> managedBy(List<Grant> grants, UUID tenantId, LocalDate from, LocalDate to) {
		Set<UUID> managers = new HashSet<>(), ids = new HashSet<>();
		for (Grant g : grants) if (g.type().equals("ORG_UNIT") && g.employeeId() != null) managers.add(g.employeeId());
		for (UUID manager : managers)
			for (LocalDate start = from; !start.isAfter(to); start = start.plusDays(WINDOW_DAYS + 1L)) {
				LocalDate end = start.plusDays(WINDOW_DAYS).isAfter(to) ? to : start.plusDays(WINDOW_DAYS);
				ids.addAll(managed.of(tenantId, manager, start, end));
			}
		return ids;
	}

	private static boolean isCompany(Grant g, UUID tenantId) {
		return g.type().equals("COMPANY") && (g.scopeId() == null || g.scopeId().equals(tenantId));
	}

	public record Visible(boolean all, Set<UUID> ids) {
		public boolean contains(UUID employeeId) { return all || ids.contains(employeeId); }
	}

	public void requireCompany(String permission, UUID tenantId) {
		if (grants(permission).stream().noneMatch(g -> g.type().equals("COMPANY")
				&& (g.scopeId() == null || (tenantId != null && g.scopeId().equals(tenantId))))) {
			throw new AccessDeniedException("Cần quyền quản lý trong phạm vi công ty");
		}
	}

	@Transactional(readOnly = true)
	public List<Grant> grants(String permission) {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()) return List.of();
		UUID userId;
		try { userId = UUID.fromString(authentication.getName()); }
		catch (IllegalArgumentException ex) { return List.of(); }
		return jdbc.query("""
				SELECT DISTINCT a.scope_type, a.scope_id, u.employee_id
				FROM role_assignments a JOIN users u ON u.id = a.user_id
				JOIN role_permissions rp ON rp.role_id = a.role_id
				JOIN permissions p ON p.id = rp.permission_id
				WHERE u.id = ? AND u.status = 'ACTIVE' AND p.code = ?
				AND a.valid_from <= CURRENT_DATE AND (a.valid_to IS NULL OR a.valid_to > CURRENT_DATE)
				""", (rs, n) -> new Grant(rs.getString(1), rs.getObject(2, UUID.class),
					rs.getObject(3, UUID.class)), userId, permission);
	}
}
