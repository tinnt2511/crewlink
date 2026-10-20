package vn.crewlink.organization;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** API đọc PostgreSQL, không phụ thuộc độ trễ của projection Neo4j. */
@Service
@Transactional(readOnly = true)
public class OrganizationQuery {
	private final JdbcTemplate jdbc;
	private final CompanyMode companyMode;
	public OrganizationQuery(JdbcTemplate jdbc,
			@Value("${crewlink.organization.company-mode:MULTIPLE}") CompanyMode companyMode) {
		this.jdbc = jdbc;
		this.companyMode = companyMode;
	}

	public record Company(UUID id, String code, String name) {}

	/** Chế độ triển khai: một công ty duy nhất hay nhiều công ty (tenants). */
	public CompanyMode companyMode() { return companyMode; }

	/** Công ty tạo sớm nhất — công ty mặc định khi hệ thống chỉ có một công ty hoặc nhân viên chưa thuộc công ty nào. */
	public Optional<Company> firstCompany() {
		return jdbc.query("SELECT id, code, name FROM tenants ORDER BY created_at, id LIMIT 1", COMPANY).stream().findFirst();
	}

	public Optional<Company> company(UUID id) {
		return jdbc.query("SELECT id, code, name FROM tenants WHERE id = ?", COMPANY, id).stream().findFirst();
	}

	private static final org.springframework.jdbc.core.RowMapper<Company> COMPANY = (rs, n) ->
			new Company(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3));

	public UUID tenantOfUnit(UUID id) { return tenant("org_units", id); }
	public UUID tenantOfWorkSite(UUID id) { return tenant("work_sites", id); }
	public String tenantName(UUID id) {
		return jdbc.query("SELECT name FROM tenants WHERE id = ?", (rs, n) -> rs.getString(1), id)
				.stream().findFirst().orElseThrow(() -> new NoSuchElementException("Không tìm thấy công ty: " + id));
	}
	public UUID tenantIdOfCode(String code) {
		return jdbc.query("SELECT id FROM tenants WHERE code = ?", (rs, n) -> rs.getObject(1, UUID.class), code)
				.stream().findFirst().orElseThrow(() -> new NoSuchElementException("Không tìm thấy công ty: " + code));
	}
	public record WorkSiteFence(UUID tenantId, java.math.BigDecimal lat, java.math.BigDecimal lng, Integer radiusM, String status) {}
	public WorkSiteFence workSiteFence(UUID id) {
		return jdbc.query("SELECT tenant_id, lat, lng, radius_m, status FROM work_sites WHERE id = ?",
				(rs, n) -> new WorkSiteFence(rs.getObject(1, UUID.class), rs.getBigDecimal(2), rs.getBigDecimal(3),
						rs.getObject(4, Integer.class), rs.getString(5)), id).stream().findFirst()
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy công trình: " + id));
	}
	private UUID tenant(String table, UUID id) {
		return jdbc.query("SELECT tenant_id FROM " + table + " WHERE id = ?",
				(rs, n) -> rs.getObject(1, UUID.class), id).stream().findFirst()
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy đơn vị/địa điểm: " + id));
	}

	public List<UUID> descendants(UUID root, LocalDate date) {
		return jdbc.query("""
				WITH RECURSIVE tree(id, tenant_id) AS (
				 SELECT id, tenant_id FROM org_units WHERE id = ?
				 UNION
				 SELECT u.id, u.tenant_id FROM org_units u
				 JOIN org_unit_versions v ON v.org_unit_id = u.id
				 JOIN tree t ON t.id = v.parent_id AND t.tenant_id = u.tenant_id
				 WHERE v.effective_from <= ? AND (v.effective_to IS NULL OR v.effective_to > ?)
				) SELECT id FROM tree
				""", (rs, n) -> rs.getObject(1, UUID.class), root, date, date);
	}

	/** Trưởng đơn vị (tổ trưởng/quản lý) theo phiên bản hiệu lực tại ngày; rỗng nếu chưa chỉ định. */
	public java.util.Optional<UUID> headAt(UUID orgUnitId, LocalDate date) {
		return jdbc.query("SELECT head_employee_id FROM org_unit_versions WHERE org_unit_id = ? AND effective_from <= ? "
				+ "AND (effective_to IS NULL OR effective_to > ?)", (rs, n) -> rs.getObject(1, UUID.class), orgUnitId, date, date)
				.stream().filter(java.util.Objects::nonNull).findFirst();
	}
	public java.util.Optional<UUID> parentAt(UUID orgUnitId, LocalDate date) {
		return jdbc.query("SELECT parent_id FROM org_unit_versions WHERE org_unit_id = ? AND effective_from <= ? "
				+ "AND (effective_to IS NULL OR effective_to > ?)", (rs, n) -> rs.getObject(1, UUID.class), orgUnitId, date, date)
				.stream().filter(java.util.Objects::nonNull).findFirst();
	}
	public String unitNameAt(UUID orgUnitId, LocalDate date) {
		return jdbc.query("SELECT name FROM org_unit_versions WHERE org_unit_id = ? AND effective_from <= ? "
				+ "AND (effective_to IS NULL OR effective_to > ?)", (rs, n) -> rs.getString(1), orgUnitId, date, date)
				.stream().findFirst().orElse(null);
	}
	public String workSiteName(UUID id) {
		return jdbc.query("SELECT name FROM work_sites WHERE id = ?", (rs, n) -> rs.getString(1), id).stream().findFirst().orElse(null);
	}

	/** Phiên bản mới nhất của mỗi đơn vị, dạng đầy đủ như {@link OrgUnitChanged}; dùng đối soát read model đồ thị. */
	public record OrgUnitState(UUID id, UUID tenantId, String code, UUID parentId, String name, UUID headEmployeeId,
			LocalDate effectiveFrom, LocalDate effectiveTo) {}
	public List<OrgUnitState> orgUnitSnapshot(UUID tenantId) {
		return jdbc.query("""
				SELECT DISTINCT ON (u.id) u.id, u.tenant_id, u.code, v.parent_id, v.name, v.head_employee_id, v.effective_from, v.effective_to
				FROM org_units u JOIN org_unit_versions v ON v.org_unit_id = u.id WHERE u.tenant_id = ?
				ORDER BY u.id, v.effective_from DESC
				""", (rs, n) -> new OrgUnitState(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
				rs.getObject(4, UUID.class), rs.getString(5), rs.getObject(6, UUID.class), rs.getObject(7, LocalDate.class),
				rs.getObject(8, LocalDate.class)), tenantId);
	}

	/** Mọi đơn vị kể cả đơn vị chưa có phiên bản (không có trong {@link #orgUnitSnapshot()}); dùng để không dọn nhầm node đồ thị. */
	public List<UUID> orgUnitIds(UUID tenantId) { return jdbc.query("SELECT id FROM org_units WHERE tenant_id = ?", (rs, n) -> rs.getObject(1, UUID.class), tenantId); }

	/** Mọi công ty, để đối soát chạy tuần tự từng tenant. */
	public List<UUID> tenantIds() { return jdbc.query("SELECT id FROM tenants ORDER BY created_at, id", (rs, n) -> rs.getObject(1, UUID.class)); }

	public record HeadSpan(UUID orgUnitId, UUID tenantId, UUID headEmployeeId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
	/** Lịch sử trưởng đơn vị theo từng phiên bản (cũ → mới), chỉ các phiên bản có chỉ định trưởng; dùng đối soát cạnh MANAGES. */
	public List<HeadSpan> headSnapshot(UUID tenantId) {
		return jdbc.query("SELECT u.id, u.tenant_id, v.head_employee_id, v.effective_from, v.effective_to FROM org_units u "
				+ "JOIN org_unit_versions v ON v.org_unit_id = u.id WHERE u.tenant_id = ? AND v.head_employee_id IS NOT NULL ORDER BY v.effective_from",
				(rs, n) -> new HeadSpan(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
						rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class)), tenantId);
	}

	public record WorkSiteState(UUID id, UUID tenantId, String name, String address, java.math.BigDecimal lat,
			java.math.BigDecimal lng, Integer radiusM, String status) {}
	public List<WorkSiteState> workSiteSnapshot(UUID tenantId) {
		return jdbc.query("SELECT id, tenant_id, name, address, lat, lng, radius_m, status FROM work_sites WHERE tenant_id = ?",
				(rs, n) -> new WorkSiteState(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getObject(7, Integer.class), rs.getString(8)), tenantId);
	}
}
