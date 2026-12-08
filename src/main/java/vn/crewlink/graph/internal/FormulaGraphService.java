package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import vn.crewlink.payroll.FormulaChanged;
import vn.crewlink.payroll.PayrollGraphSnapshot;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.payroll.PayrollPolicyVariables;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.policy.PolicyResolution;

/**
 * Đồ thị công thức lương: thứ tự tính, phát hiện vòng lặp và phân tích tác động. Phiên bản công thức đọc từ Postgres; việc duyệt đồ thị làm trong
 * Java (O(V+E)) để không nổ tổ hợp trên đồ thị phụ thuộc dạng kim cương.
 * <p>
 * Chặn lưu công thức tạo vòng lặp nằm ở payroll; đây là phần phân tích/kiểm tra. Thứ tự tính dùng đúng thuật toán của engine (DFS hậu thứ tự theo {@code sortOrder, code}, phụ thuộc theo
 * thứ tự biến trong công thức) trên phiên bản hiệu lực tại ngày, nên khớp {@code PayrollComponentOrder}.
 */
@Service
class FormulaGraphService {
	private final PayrollGraphSnapshot formulas;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	private final PolicyQuery policies;
	FormulaGraphService(PayrollGraphSnapshot formulas, DataScopeService scopes, EmployeeQuery employees, PolicyQuery policies) {
		this.formulas = formulas; this.scopes = scopes; this.employees = employees; this.policies = policies;
	}

	/** Biến hệ thống mà bất kỳ phiên bản nào của bất kỳ thành phần nào đã dùng (biến vẫn hợp lệ dù phiên bản mới không dùng nữa). */
	private static Set<String> systemVariables(List<FormulaChanged> all) {
		Set<String> variables = new HashSet<>();
		all.forEach(f -> variables.addAll(f.systemVariables()));
		return variables;
	}

	FormulaOrder order(UUID tenantId, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_PAYROLL_QUERY, tenantId);
		List<FormulaChanged> all = formulas.formulas(tenantId);
		Map<String, ComponentStep> byCode = effectiveSteps(all, date);
		if (byCode.isEmpty()) throw new NoSuchElementException("Chưa có thành phần lương hiệu lực tại ngày " + date);
		Set<String> variables = systemVariables(all);

		Map<String, List<String>> deps = new LinkedHashMap<>();
		byCode.forEach((code, step) -> deps.put(code, step.dependsOn()));
		List<String> unresolved = new ArrayList<>();
		deps.forEach((code, refs) -> refs.stream().filter(ref -> !deps.containsKey(ref) && !variables.contains(ref)).forEach(ref -> unresolved.add(code + " → " + ref)));
		List<ComponentStep> ordered = new ArrayList<>();
		Set<String> done = new LinkedHashSet<>(), visiting = new LinkedHashSet<>();
		for (String node : deps.keySet()) visit(node, deps, done, visiting, ordered, byCode);
		return new FormulaOrder(date, ordered, unresolved);
	}

	/** Cùng thuật toán và thứ tự duyệt với {@code Formula.topologicalOrder} của engine lương. */
	private static void visit(String node, Map<String, List<String>> deps, Set<String> done, Set<String> visiting, List<ComponentStep> order,
			Map<String, ComponentStep> byCode) {
		if (done.contains(node)) return;
		if (!visiting.add(node)) throw new BusinessConflictException("Công thức tham chiếu vòng: " + String.join(" → ", visiting) + " → " + node);
		for (String dependency : deps.getOrDefault(node, List.of()))
			if (deps.containsKey(dependency)) visit(dependency, deps, done, visiting, order, byCode);
		visiting.remove(node);
		done.add(node);
		order.add(byCode.get(node));
	}

	/** Các vòng phụ thuộc đang có trong đồ thị (tối đa 5, mỗi back-edge một đường đi). Rỗng nghĩa là đồ thị là DAG. */
	List<FormulaCycle> cycles(UUID tenantId, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_PAYROLL_QUERY, tenantId);
		Map<String, Set<String>> adjacency = adjacency(formulas.formulas(tenantId), date);
		List<FormulaCycle> found = new ArrayList<>();
		Set<String> done = new HashSet<>();
		for (String start : new ArrayList<>(adjacency.keySet())) {
			if (done.contains(start) || found.size() >= 5) continue;
			dfs(start, adjacency, done, new ArrayList<>(), new HashSet<>(), found);
		}
		return found;
	}

	private static void dfs(String node, Map<String, Set<String>> adjacency, Set<String> done, List<String> path, Set<String> onPath, List<FormulaCycle> found) {
		if (found.size() >= 5 || done.contains(node)) return;
		path.add(node); onPath.add(node);
		for (String next : adjacency.getOrDefault(node, Set.of())) {
			if (onPath.contains(next)) {
				List<String> cycle = new ArrayList<>(path.subList(path.indexOf(next), path.size())); cycle.add(next);
				found.add(new FormulaCycle(cycle));
			}
			else dfs(next, adjacency, done, path, onPath, found);
		}
		path.remove(path.size() - 1); onPath.remove(node); done.add(node);
	}

	FormulaImpact impact(UUID tenantId, String code, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_PAYROLL_QUERY, tenantId);
		List<FormulaChanged> all = formulas.formulas(tenantId);
		String kind = all.stream().anyMatch(f -> f.code().equals(code)) ? "PayComponent" : systemVariables(all).contains(code) ? "Variable" : null;
		if (kind == null) throw new NoSuchElementException("Không tìm thấy thành phần hoặc biến: " + code);
		// Đồ thị dựng từ phiên bản công thức hiệu lực tại ngày (cùng nguồn với order), không phải phiên bản mới nhất.
		Map<String, ComponentStep> effective = effectiveSteps(all, date);
		Map<String, Set<String>> dependents = new HashMap<>(); // đích → những thành phần phụ thuộc trực tiếp vào nó
		for (ComponentStep step : effective.values()) for (String to : step.dependsOn()) dependents.computeIfAbsent(to, k -> new LinkedHashSet<>()).add(step.code());
		Map<String, Integer> depth = new LinkedHashMap<>();
		Deque<String> queue = new ArrayDeque<>(); queue.add(code); depth.put(code, 0);
		while (!queue.isEmpty()) {
			String current = queue.poll();
			for (String dependent : dependents.getOrDefault(current, Set.of()))
				if (!depth.containsKey(dependent)) { depth.put(dependent, depth.get(current) + 1); queue.add(dependent); }
		}
		depth.remove(code);
		List<ImpactedComponent> components = depth.entrySet().stream().map(e -> {
			ComponentStep m = effective.get(e.getKey());
			return new ImpactedComponent(e.getKey(), m == null ? null : m.name(), m == null ? null : m.kind(), e.getValue());
		}).sorted(Comparator.comparingInt(ImpactedComponent::depth).thenComparing(ImpactedComponent::code)).toList();
		// Đích được dùng tại ngày đó nếu chính nó là thành phần hiệu lực hoặc có thành phần hiệu lực tham chiếu tới nó.
		boolean used = effective.containsKey(code) || dependents.containsKey(code);
		var binding = PayrollPolicyVariables.of(code);
		if (!used) return new FormulaImpact(code, kind, date, components, 0, "NONE", null, List.of());
		if (binding.isEmpty())
			return new FormulaImpact(code, kind, date, components, employees.activeSummaries(tenantId).size(), "TENANT", null, List.of());
		// Biến lấy từ chính sách: chỉ nhân viên có chính sách thắng tại ngày đó mới nhận giá trị (nguồn Postgres, cùng bộ phân giải với engine).
		List<UUID> active = employees.activeSummaries(tenantId).stream().map(EmployeeQuery.Summary::id).toList();
		Map<UUID, PolicyResolution> resolved = policies.resolveAll(tenantId, active, binding.get().policyType(), date);
		Map<String, long[]> counts = new LinkedHashMap<>();
		Map<String, ImpactedGroup> heads = new HashMap<>();
		for (PolicyResolution r : resolved.values()) {
			var w = r.winner();
			String key = w.assignmentId().toString();
			counts.computeIfAbsent(key, k -> new long[1])[0]++;
			heads.putIfAbsent(key, new ImpactedGroup(binding.get().policyType(), r.policyId(), r.name(), w.level(), w.targetId(), 0));
		}
		List<ImpactedGroup> groups = counts.entrySet().stream().map(e -> {
			ImpactedGroup h = heads.get(e.getKey());
			return new ImpactedGroup(h.policyType(), h.policyId(), h.policyName(), h.level(), h.targetId(), e.getValue()[0]);
		}).sorted(Comparator.comparingLong(ImpactedGroup::employees).reversed().thenComparing(ImpactedGroup::policyName)).toList();
		return new FormulaImpact(code, kind, date, components, resolved.size(), "POLICY", binding.get().policyType(), groups);
	}

	/** Thành phần hiệu lực tại ngày kèm các tham chiếu (thành phần khác và biến), theo thứ tự {@code sortOrder, code}. */
	private static Map<String, ComponentStep> effectiveSteps(List<FormulaChanged> all, LocalDate date) {
		List<FormulaChanged> effective = all.stream().filter(f -> !f.effectiveFrom().isAfter(date) && (f.effectiveTo() == null || f.effectiveTo().isAfter(date)))
				.sorted(Comparator.comparingInt(FormulaChanged::sortOrder).thenComparing(FormulaChanged::code)).toList();
		Map<String, ComponentStep> byCode = new LinkedHashMap<>();
		for (FormulaChanged f : effective) byCode.put(f.code(), new ComponentStep(f.code(), f.name(), f.kind(), f.sortOrder(), f.variables()));
		return byCode;
	}

	/** Cạnh phụ thuộc giữa các thành phần hiệu lực tại ngày (bỏ cạnh tới biến), nguồn → các đích. */
	private static Map<String, Set<String>> adjacency(List<FormulaChanged> all, LocalDate date) {
		Map<String, ComponentStep> effective = effectiveSteps(all, date);
		Map<String, Set<String>> adjacency = new LinkedHashMap<>();
		for (ComponentStep step : effective.values()) {
			Set<String> to = new LinkedHashSet<>();
			for (String ref : step.dependsOn()) if (effective.containsKey(ref)) to.add(ref);
			adjacency.put(step.code(), to);
		}
		return adjacency;
	}
}
