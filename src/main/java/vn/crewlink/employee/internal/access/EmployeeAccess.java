package vn.crewlink.employee.internal.access;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.organization.OrganizationQuery;

@Service
public class EmployeeAccess {
	private final DataScopeService scopes;
	private final OrganizationQuery organizations;
	private final JdbcTemplate jdbc;
	public EmployeeAccess(DataScopeService scopes, OrganizationQuery organizations, JdbcTemplate jdbc) {
		this.scopes = scopes; this.organizations = organizations; this.jdbc = jdbc;
	}

	/** null biểu thị COMPANY toàn deployment theo ADR single-tenant hiện có. */
	public Set<UUID> visibleIds(String permission) {
		Set<UUID> ids = new HashSet<>();
		for (var grant : scopes.grants(permission)) {
			if (grant.type().equals("COMPANY")) {
				if (grant.scopeId() == null) return null;
				ids.addAll(jdbc.query("SELECT id FROM employees WHERE tenant_id = ?",
						(rs, n) -> rs.getObject(1, UUID.class), grant.scopeId()));
			} else if (grant.type().equals("SELF") && grant.employeeId() != null) {
				ids.add(grant.employeeId());
			} else if (grant.scopeId() != null && grant.type().equals("ORG_UNIT")) {
				for (UUID unit : organizations.descendants(grant.scopeId(), LocalDate.now())) {
					ids.addAll(assigned("org_unit_id", unit));
				}
			} else if (grant.scopeId() != null && grant.type().equals("WORK_SITE")) {
				ids.addAll(assigned("work_site_id", grant.scopeId()));
			}
		}
		return Set.copyOf(ids);
	}

	private java.util.List<UUID> assigned(String column, UUID id) {
		return jdbc.query("SELECT employee_id FROM employee_assignments WHERE " + column + " = ? "
				+ "AND status = 'ACTIVE' AND effective_from <= CURRENT_DATE AND (effective_to IS NULL OR effective_to > CURRENT_DATE)",
				(rs, n) -> rs.getObject(1, UUID.class), id);
	}

	public UUID userId() {
		try {
			return UUID.fromString(SecurityContextHolder.getContext().getAuthentication().getName());
		} catch (RuntimeException ex) {
			throw new AccessDeniedException("Không xác định được người thao tác");
		}
	}

	public void requirePosition(UUID positionId, UUID unitId) {
		UUID positionUnit = jdbc.query("SELECT org_unit_id FROM positions WHERE id = ?",
				(rs, n) -> rs.getObject(1, UUID.class), positionId).stream().findFirst()
				.orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy vị trí: " + positionId));
		if (!positionUnit.equals(unitId)) throw new IllegalArgumentException("Vị trí phải thuộc đơn vị điều động đến");
	}

	public void requireEmployee(String permission, UUID id) {
		Set<UUID> ids = visibleIds(permission);
		if (ids != null && !ids.contains(id)) deny();
	}

	public void requireCompany(String permission, UUID tenantId) {
		if (scopes.grants(permission).stream().noneMatch(g -> g.type().equals("COMPANY")
				&& (g.scopeId() == null || g.scopeId().equals(tenantId)))) deny();
	}

	public void requireDestination(String permission, UUID tenantId, UUID unit, UUID site, LocalDate date) {
		if (!organizations.tenantOfUnit(unit).equals(tenantId)
				|| (site != null && !organizations.tenantOfWorkSite(site).equals(tenantId))) {
			throw new IllegalArgumentException("Đơn vị và địa điểm phải thuộc cùng công ty với nhân viên");
		}
		boolean allowed = scopes.grants(permission).stream().anyMatch(g -> switch (g.type()) {
			case "COMPANY" -> g.scopeId() == null || g.scopeId().equals(tenantId);
			case "ORG_UNIT" -> g.scopeId() != null && organizations.descendants(g.scopeId(), date).contains(unit);
			case "WORK_SITE" -> site != null && site.equals(g.scopeId());
			default -> false;
		});
		if (!allowed) deny();
	}

	public boolean canReadUnit(String permission, UUID unit) {
		UUID tenant = organizations.tenantOfUnit(unit);
		return scopes.grants(permission).stream().anyMatch(g ->
				(g.type().equals("COMPANY") && (g.scopeId() == null || g.scopeId().equals(tenant)))
				|| (g.type().equals("ORG_UNIT") && g.scopeId() != null
				&& organizations.descendants(g.scopeId(), LocalDate.now()).contains(unit)));
	}

	public void requireUnit(String permission, UUID unit) {
		if (!canReadUnit(permission, unit)) deny();
	}

	public void requireCatalogWrite() {
		if (scopes.grants("EMPLOYEE_WRITE").stream().noneMatch(g -> g.type().equals("COMPANY") && g.scopeId() == null)) deny();
	}

	private void deny() { throw new AccessDeniedException("Ngoài phạm vi dữ liệu được cấp quyền"); }
}
