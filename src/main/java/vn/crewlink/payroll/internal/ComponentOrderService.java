package vn.crewlink.payroll.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.payroll.PayrollComponentOrder;
import vn.crewlink.platform.BusinessConflictException;

/** Chọn phiên bản hiệu lực cuối kỳ cho từng thành phần, kiểm phụ thuộc và sắp thứ tự tính; dùng chung cho chạy lương và truy vấn thứ tự. */
@Service
class ComponentOrderService implements PayrollComponentOrder {
	record Resolved(PayComponent component, PayComponentVersion version, Formula formula) {}
	private final PayComponentRepository components;
	private final PayComponentVersionRepository versions;
	ComponentOrderService(PayComponentRepository components, PayComponentVersionRepository versions) {
		this.components = components; this.versions = versions;
	}

	@Override
	@Transactional(readOnly = true)
	public List<String> evaluationOrder(UUID tenantId, LocalDate periodEnd) {
		return resolve(tenantId, periodEnd).stream().map(r -> r.component().getCode()).toList();
	}

	/** Thành phần đã chọn version hiệu lực cuối kỳ, theo thứ tự tính, kèm công thức đã parse để dùng lại cho mọi nhân viên. */
	List<Resolved> resolve(UUID tenantId, LocalDate periodEnd) {
		Map<UUID, List<PayComponentVersion>> byComponent = new HashMap<>();
		for (PayComponentVersion v : versions.findByTenantIdOrderByComponentIdAscVersionDesc(tenantId))
			byComponent.computeIfAbsent(v.getComponentId(), k -> new ArrayList<>()).add(v);
		Map<String, Resolved> byCode = new LinkedHashMap<>();
		for (PayComponent component : components.findByTenantIdOrderBySortOrderAscCodeAsc(tenantId)) {
			byComponent.getOrDefault(component.getId(), List.of()).stream().filter(v -> v.isEffectiveAt(periodEnd)).findFirst()
					.ifPresent(v -> byCode.put(component.getCode(), new Resolved(component, v, Formula.parse(v.getFormula()))));
		}
		if (byCode.isEmpty()) throw new BusinessConflictException("Chưa cấu hình thành phần lương hiệu lực cho kỳ này");
		Map<String, Set<String>> graph = new LinkedHashMap<>();
		byCode.forEach((code, step) -> graph.put(code, step.formula().variables()));
		for (var entry : graph.entrySet())
			for (String variable : entry.getValue())
				if (!PayrollVariables.isSystem(variable) && !graph.containsKey(variable))
					throw new BusinessConflictException("Thành phần " + entry.getKey() + " tham chiếu " + variable + " chưa có hiệu lực trong kỳ");
		return Formula.topologicalOrder(graph).stream().map(byCode::get).toList();
	}
}
