package vn.crewlink.policy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.OrganizationQuery;

/**
 * Đọc trực tiếp Postgres. {@link #resolve} là bộ phân giải tham chiếu (chính sách cụ thể nhất + nguồn gốc) dùng để đối chiếu với
 * read model Neo4j; {@link #snapshot} trả trạng thái đầy đủ dưới dạng event cho job đối soát.
 */
@Service
@Transactional(readOnly = true)
public class PolicyQuery {
	private static final int MAX_DEPTH = 12;
	private static final ObjectMapper JSON = new ObjectMapper();
	private final JdbcTemplate jdbc;
	private final EmployeeQuery employees;
	private final OrganizationQuery organization;
	public PolicyQuery(JdbcTemplate jdbc, EmployeeQuery employees, OrganizationQuery organization) {
		this.jdbc = jdbc; this.employees = employees; this.organization = organization;
	}

	/**
	 * Thứ tự ưu tiên: cá nhân > vị trí > đơn vị gần nhất (đi lên cây tổ chức tại ngày đó) > công ty. Mỗi (loại, đối tượng) chỉ có tối đa một
	 * lượt gán hiệu lực tại một ngày (exclusion constraint) nên không cần quy tắc phá hòa.
	 */
	public Optional<PolicyResolution> resolve(UUID tenantId, UUID employeeId, String type, LocalDate date) {
		List<PolicyResolution.Candidate> candidates = new ArrayList<>();
		candidates.addAll(at(tenantId, type, PolicyTargetTypes.EMPLOYEE, employeeId, date, 0));
		employees.positionAt(employeeId, date).ifPresent(position -> candidates.addAll(at(tenantId, type, PolicyTargetTypes.POSITION, position, date, 0)));
		UUID unit = employees.assignmentAt(employeeId, date).orgUnitId();
		java.util.Set<UUID> seen = new java.util.HashSet<>();
		for (int depth = 0; unit != null && depth <= MAX_DEPTH && seen.add(unit); depth++) {
			candidates.addAll(at(tenantId, type, PolicyTargetTypes.ORG_UNIT, unit, date, depth));
			unit = organization.parentAt(unit, date).orElse(null);
		}
		candidates.addAll(at(tenantId, type, PolicyTargetTypes.TENANT, tenantId, date, 0));
		if (candidates.isEmpty()) return Optional.empty();
		candidates.sort(Comparator.comparingInt(PolicyResolution.Candidate::rank)); // sort ổn định: trong cùng cấp giữ thứ tự thu thập
		var winner = candidates.getFirst();
		return Optional.of(new PolicyResolution(winner.policyId(), type, winner.policyName(), value(winner.policyId()), List.copyOf(candidates)));
	}

	private List<PolicyResolution.Candidate> at(UUID tenantId, String type, String targetType, UUID targetId, LocalDate date, int depth) {
		return jdbc.query("""
				SELECT a.policy_id, p.name, a.id, a.effective_from, a.effective_to FROM policy_assignments a JOIN policies p ON p.id = a.policy_id
				WHERE a.tenant_id = ? AND a.policy_type = ? AND a.target_type = ? AND a.target_id = ?
				  AND a.effective_from <= ? AND (a.effective_to IS NULL OR a.effective_to > ?)
				""", (rs, n) -> new PolicyResolution.Candidate(rs.getObject(1, UUID.class), rs.getString(2), targetType, targetId, depth,
				rs.getObject(3, UUID.class), rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class)),
				tenantId, type, targetType, targetId, date, date);
	}

	private Map<String, Object> value(UUID policyId) {
		String json = jdbc.queryForObject("SELECT value::text FROM policies WHERE id = ?", String.class, policyId);
		return parse(json);
	}

	static Map<String, Object> parse(String json) {
		try { return json == null ? Map.of() : JSON.readValue(json, new TypeReference<Map<String, Object>>() {}); }
		catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException("Giá trị chính sách không phải JSON object", ex); }
	}

	/** Toàn bộ chính sách kèm lượt gán, mỗi chính sách một event; dùng đối soát read model. */
	public List<PolicyChanged> snapshot(UUID tenantId) {
		Instant now = Instant.now();
		Map<UUID, List<PolicyChanged.Assignment>> assignments = new HashMap<>();
		jdbc.query("SELECT policy_id, id, target_type, target_id, effective_from, effective_to FROM policy_assignments WHERE tenant_id = ?", rs -> {
			assignments.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>()).add(new PolicyChanged.Assignment(
					rs.getObject(2, UUID.class), rs.getString(3), rs.getObject(4, UUID.class), rs.getObject(5, LocalDate.class), rs.getObject(6, LocalDate.class)));
		}, tenantId);
		return jdbc.query("SELECT id, tenant_id, type, name, value::text FROM policies WHERE tenant_id = ?", (rs, n) -> new PolicyChanged(rs.getObject(2, UUID.class),
				rs.getObject(1, UUID.class), rs.getString(3), rs.getString(4), parse(rs.getString(5)),
				assignments.getOrDefault(rs.getObject(1, UUID.class), List.of()), now), tenantId);
	}
}
