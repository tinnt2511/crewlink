package vn.crewlink.policy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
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

	/** Tra các lượt gán hiệu lực theo (cấp, đối tượng, độ sâu); một truy vấn mỗi lần (resolve đơn) hoặc đọc từ chỉ mục đã nạp (resolveAll). */
	private interface Lookup { List<PolicyResolution.Candidate> at(String targetType, UUID targetId, int depth); }

	/**
	 * Thứ tự ưu tiên: cá nhân > vị trí > đơn vị gần nhất (đi lên cây tổ chức tại ngày đó) > công ty. Mỗi (loại, đối tượng) chỉ có tối đa một
	 * lượt gán hiệu lực tại một ngày (exclusion constraint) nên không cần quy tắc phá hòa.
	 */
	public Optional<PolicyResolution> resolve(UUID tenantId, UUID employeeId, String type, LocalDate date) {
		Lookup lookup = (targetType, targetId, depth) -> at(tenantId, type, targetType, targetId, date, depth);
		UUID position = employees.positionAt(employeeId, date).orElse(null);
		UUID unit = employees.assignmentAt(employeeId, date).orgUnitId();
		return pick(tenantId, employeeId, position, unit, date, lookup, organization::parentAt).map(winner -> toResolution(type, winner));
	}

	/**
	 * Phân giải cho cả lô nhân viên bằng đúng thuật toán của {@link #resolve} (chung {@link #pick}) nhưng chỉ tốn một truy vấn lượt gán,
	 * một truy vấn vị trí/đơn vị và một lần đi lên cây mỗi đơn vị; engine lương/phép dùng để khỏi truy vấn từng nhân viên.
	 * Nhân viên không có chính sách hiệu lực vắng mặt trong kết quả; nhân viên chưa có điều động hiệu lực coi như không có đơn vị/vị trí.
	 */
	public Map<UUID, PolicyResolution> resolveAll(UUID tenantId, Collection<UUID> employeeIds, String type, LocalDate date) {
		Map<String, List<PolicyResolution.Candidate>> index = new HashMap<>();
		Map<UUID, Map<String, Object>> values = new HashMap<>();
		jdbc.query("""
				SELECT a.policy_id, p.name, a.id, a.effective_from, a.effective_to, a.target_type, a.target_id, p.value::text
				FROM policy_assignments a JOIN policies p ON p.id = a.policy_id
				WHERE a.tenant_id = ? AND a.policy_type = ? AND a.effective_from <= ? AND (a.effective_to IS NULL OR a.effective_to > ?)
				""", rs -> {
			UUID policyId = rs.getObject(1, UUID.class);
			String targetType = rs.getString(6);
			UUID targetId = rs.getObject(7, UUID.class);
			index.computeIfAbsent(targetType + ":" + targetId, k -> new ArrayList<>()).add(new PolicyResolution.Candidate(policyId, rs.getString(2),
					targetType, targetId, 0, rs.getObject(3, UUID.class), rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class)));
			String json = rs.getString(8);
			values.computeIfAbsent(policyId, k -> parse(json));
		}, tenantId, type, date, date);
		Map<UUID, PolicyResolution> result = new HashMap<>();
		if (index.isEmpty()) return result;
		Map<UUID, UUID> positions = employees.positionsAt(tenantId, date);
		Map<UUID, EmployeeQuery.Assignment> assignments = employees.assignmentsAt(tenantId, date);
		Map<UUID, Optional<UUID>> parents = new HashMap<>();
		Lookup lookup = (targetType, targetId, depth) -> index.getOrDefault(targetType + ":" + targetId, List.of()).stream()
				.map(c -> new PolicyResolution.Candidate(c.policyId(), c.policyName(), c.level(), c.targetId(), depth, c.assignmentId(), c.effectiveFrom(), c.effectiveTo())).toList();
		for (UUID employeeId : employeeIds) {
			EmployeeQuery.Assignment assignment = assignments.get(employeeId);
			pick(tenantId, employeeId, positions.get(employeeId), assignment == null ? null : assignment.orgUnitId(), date, lookup,
					(unit, d) -> parents.computeIfAbsent(unit, u -> organization.parentAt(u, d))).ifPresent(winner ->
				result.put(employeeId, new PolicyResolution(winner.policyId(), type, winner.policyName(), values.get(winner.policyId()), winner.candidates())));
		}
		return result;
	}

	/** Kết quả trung gian: ứng viên thắng kèm toàn bộ ứng viên đã xếp hạng. */
	private record Picked(UUID policyId, String policyName, List<PolicyResolution.Candidate> candidates) {}

	/** Thu thập ứng viên theo thứ tự cấp rồi xếp hạng; dùng chung cho resolve đơn và theo lô để hai đường không thể lệch nhau. */
	private Optional<Picked> pick(UUID tenantId, UUID employeeId, UUID position, UUID unit, LocalDate date, Lookup lookup,
			java.util.function.BiFunction<UUID, LocalDate, Optional<UUID>> parentOf) {
		List<PolicyResolution.Candidate> candidates = new ArrayList<>(lookup.at(PolicyTargetTypes.EMPLOYEE, employeeId, 0));
		if (position != null) candidates.addAll(lookup.at(PolicyTargetTypes.POSITION, position, 0));
		java.util.Set<UUID> seen = new java.util.HashSet<>();
		for (int depth = 0; unit != null && depth <= MAX_DEPTH && seen.add(unit); depth++) {
			candidates.addAll(lookup.at(PolicyTargetTypes.ORG_UNIT, unit, depth));
			unit = parentOf.apply(unit, date).orElse(null);
		}
		candidates.addAll(lookup.at(PolicyTargetTypes.TENANT, tenantId, 0));
		if (candidates.isEmpty()) return Optional.empty();
		candidates.sort(Comparator.comparingInt(PolicyResolution.Candidate::rank)); // sort ổn định: trong cùng cấp giữ thứ tự thu thập
		var winner = candidates.getFirst();
		return Optional.of(new Picked(winner.policyId(), winner.policyName(), List.copyOf(candidates)));
	}

	private PolicyResolution toResolution(String type, Picked winner) {
		return new PolicyResolution(winner.policyId(), type, winner.policyName(), value(winner.policyId()), winner.candidates());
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
