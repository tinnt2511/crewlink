package vn.crewlink.payroll.internal;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.payroll.PayrollPermissions;
import vn.crewlink.platform.BusinessConflictException;

@Service
class ComponentService {
	private final PayComponentRepository components;
	private final PayComponentVersionRepository versions;
	private final PayrollAccess access;
	private final AuditTrail audit;
	ComponentService(PayComponentRepository components, PayComponentVersionRepository versions,
			PayrollAccess access, AuditTrail audit) {
		this.components = components; this.versions = versions; this.access = access; this.audit = audit;
	}

	@Transactional(readOnly = true)
	List<ComponentView> list(UUID tenantId) {
		access.requireCompany(PayrollPermissions.PAYROLL_READ, tenantId);
		Map<UUID, List<PayComponentVersion>> byComponent = new HashMap<>();
		for (PayComponentVersion v : versions.findByTenantIdOrderByComponentIdAscVersionDesc(tenantId))
			byComponent.computeIfAbsent(v.getComponentId(), k -> new java.util.ArrayList<>()).add(v);
		return components.findByTenantIdOrderBySortOrderAscCodeAsc(tenantId).stream().map(c -> new ComponentView(
				c.getId(), c.getCode(), c.getName(), c.getKind(), c.getSortOrder(),
				byComponent.getOrDefault(c.getId(), List.of()).stream().map(v -> new VersionView(
						v.getVersion(), v.getFormula(), v.getEffectiveFrom(), v.getEffectiveTo())).toList())).toList();
	}

	@Transactional
	ComponentView create(UUID tenantId, ComponentRequest request) {
		access.requireCompany(PayrollPermissions.PAYROLL_CONFIGURE, tenantId);
		if (PayrollVariables.isSystem(request.code()))
			throw new IllegalArgumentException("Mã trùng biến hệ thống: " + request.code());
		if (components.existsByTenantIdAndCode(tenantId, request.code()))
			throw new BusinessConflictException("Mã thành phần đã tồn tại");
		validateFormula(tenantId, request.code(), request.formula());
		PayComponent component = components.save(new PayComponent(tenantId, request.code(), request.name(),
				request.kind(), request.sortOrder() == null ? 0 : request.sortOrder()));
		versions.save(new PayComponentVersion(tenantId, component.getId(), 1, request.formula().trim(),
				request.effectiveFrom(), access.userId()));
		audit.record(tenantId, "PAYROLL_COMPONENT", component.getId(), "CREATED", Set.of("code", "name", "kind", "formula", "effectiveFrom"));
		return view(component);
	}

	@Transactional
	ComponentView addVersion(UUID tenantId, UUID componentId, VersionRequest request) {
		access.requireCompany(PayrollPermissions.PAYROLL_CONFIGURE, tenantId);
		PayComponent component = components.findByIdAndTenantId(componentId, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy thành phần lương"));
		validateFormula(tenantId, component.getCode(), request.formula());
		List<PayComponentVersion> history = versions.findByComponentIdOrderByVersionDesc(componentId);
		PayComponentVersion latest = history.get(0);
		if (!request.effectiveFrom().isAfter(latest.getEffectiveFrom()))
			throw new BusinessConflictException("Ngày hiệu lực phải sau phiên bản hiện tại");
		if (latest.getEffectiveTo() == null) {
			latest.closeAt(request.effectiveFrom());
			// Exclusion constraint cần thấy bản cũ đã đóng trước khi insert bản mới.
			versions.saveAndFlush(latest);
		} else if (latest.getEffectiveTo().isAfter(request.effectiveFrom())) {
			throw new BusinessConflictException("Ngày hiệu lực chồng lấn phiên bản hiện có");
		}
		versions.save(new PayComponentVersion(tenantId, componentId, latest.getVersion() + 1,
				request.formula().trim(), request.effectiveFrom(), access.userId()));
		audit.record(tenantId, "PAYROLL_COMPONENT", componentId, "VERSION_ADDED", Set.of("formula", "effectiveFrom"));
		return view(component);
	}

	/**
	 * Bộ mẫu theo công thức phổ biến; chỉ cho tenant chưa có thành phần nào để không ghi đè cấu hình riêng.
	 * Công thức BHXH cần tham số pháp lý đã nhập ở module catalog, nếu thiếu lần chạy sẽ báo lỗi từng nhân viên.
	 */
	@Transactional
	List<ComponentView> seedStandard(UUID tenantId, LocalDate effectiveFrom) {
		access.requireCompany(PayrollPermissions.PAYROLL_CONFIGURE, tenantId);
		if (!components.findByTenantIdOrderBySortOrderAscCodeAsc(tenantId).isEmpty())
			throw new BusinessConflictException("Công ty đã có thành phần lương; không áp bộ mẫu");
		String[][] template = {
				{ "luong_theo_cong", "Lương theo công", "EARNING", "10", "luong_cb / cong_chuan * cong_thuc_te" },
				{ "phu_cap_co_dinh", "Phụ cấp cố định", "EARNING", "20", "phu_cap" },
				{ "bhxh_nguoi_lao_dong", "BHXH/BHYT/BHTN người lao động", "DEDUCTION", "30", "ROUND(luong_cb * tl_bhxh_nv)" },
				{ "bhxh_doanh_nghiep", "BHXH/BHYT/BHTN doanh nghiệp đóng", "INFO", "40", "ROUND(luong_cb * tl_bhxh_dn)" } };
		for (String[] row : template) {
			PayComponent component = components.save(new PayComponent(tenantId, row[0], row[1], row[2], Integer.parseInt(row[3])));
			versions.save(new PayComponentVersion(tenantId, component.getId(), 1, row[4], effectiveFrom, access.userId()));
			audit.record(tenantId, "PAYROLL_COMPONENT", component.getId(), "CREATED", Set.of("code", "name", "kind", "formula", "effectiveFrom"));
		}
		return list(tenantId);
	}

	/** Parse + kiểm biến + phát hiện vòng lặp trên toàn đồ thị trước khi lưu, để lỗi cấu hình lộ ra sớm. */
	private void validateFormula(UUID tenantId, String code, String source) {
		Formula formula = Formula.parse(source);
		Map<String, Set<String>> graph = new LinkedHashMap<>();
		Map<UUID, String> codes = new HashMap<>();
		for (PayComponent c : components.findByTenantIdOrderBySortOrderAscCodeAsc(tenantId)) codes.put(c.getId(), c.getCode());
		versions.findByTenantIdOrderByComponentIdAscVersionDesc(tenantId).stream()
				.collect(java.util.stream.Collectors.toMap(PayComponentVersion::getComponentId, v -> v, (a, b) -> a))
				.forEach((id, latest) -> graph.put(codes.get(id), Formula.parse(latest.getFormula()).variables()));
		graph.put(code, formula.variables());
		for (String variable : formula.variables())
			if (!PayrollVariables.isSystem(variable) && !graph.containsKey(variable))
				throw new IllegalArgumentException("Biến không tồn tại: " + variable);
		Formula.topologicalOrder(graph);
	}

	private ComponentView view(PayComponent c) {
		return new ComponentView(c.getId(), c.getCode(), c.getName(), c.getKind(), c.getSortOrder(),
				versions.findByComponentIdOrderByVersionDesc(c.getId()).stream().sorted(Comparator.comparingInt(PayComponentVersion::getVersion).reversed())
						.map(v -> new VersionView(v.getVersion(), v.getFormula(), v.getEffectiveFrom(), v.getEffectiveTo())).toList());
	}
}
