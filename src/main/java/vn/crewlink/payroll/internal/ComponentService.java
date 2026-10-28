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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.payroll.FormulaChanged;
import vn.crewlink.payroll.PayrollPermissions;
import vn.crewlink.platform.BusinessConflictException;

@Service
class ComponentService {
	private final PayComponentRepository components;
	private final PayComponentVersionRepository versions;
	private final PayrollAccess access;
	private final AuditTrail audit;
	private final ApplicationEventPublisher events;
	ComponentService(PayComponentRepository components, PayComponentVersionRepository versions,
			PayrollAccess access, AuditTrail audit, ApplicationEventPublisher events) {
		this.components = components; this.versions = versions; this.access = access; this.audit = audit; this.events = events;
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
		publish(component, versions.save(new PayComponentVersion(tenantId, component.getId(), 1, request.formula().trim(),
				request.effectiveFrom(), access.userId())));
		audit.record(tenantId, AuditEntityTypes.PAYROLL_COMPONENT, component.getId(), AuditActions.CREATED, Set.of("code", "name", "kind", "formula", "effectiveFrom"));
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
			publish(component, latest); // phiên bản cũ vừa đóng hiệu lực
		} else if (latest.getEffectiveTo().isAfter(request.effectiveFrom())) {
			throw new BusinessConflictException("Ngày hiệu lực chồng lấn phiên bản hiện có");
		}
		publish(component, versions.save(new PayComponentVersion(tenantId, componentId, latest.getVersion() + 1,
				request.formula().trim(), request.effectiveFrom(), access.userId())));
		audit.record(tenantId, AuditEntityTypes.PAYROLL_COMPONENT, componentId, AuditActions.VERSION_ADDED, Set.of("formula", "effectiveFrom"));
		return view(component);
	}

	/**
	 * Bộ mẫu theo công thức phổ biến (hệ số OT 150/200/300% và phụ cấp đêm 30% theo Bộ luật Lao động — sửa bằng phiên bản mới nếu quy chế công ty khác); chỉ cho tenant chưa có thành phần nào để không ghi đè cấu hình riêng.
	 * Công thức BHXH cần tham số pháp lý đã nhập ở module catalog, nếu thiếu lần chạy sẽ báo lỗi từng nhân viên.
	 */
	@Transactional
	List<ComponentView> seedStandard(UUID tenantId, LocalDate effectiveFrom) {
		access.requireCompany(PayrollPermissions.PAYROLL_CONFIGURE, tenantId);
		if (!components.findByTenantIdOrderBySortOrderAscCodeAsc(tenantId).isEmpty())
			throw new BusinessConflictException("Công ty đã có thành phần lương; không áp bộ mẫu");
		String[][] template = {
				{ "luong_theo_cong", "Lương theo công", "EARNING", "10", "luong_cb / cong_chuan * (cong_thuc_te + ngay_nghi_huong_luong)" },
				{ "phu_cap_co_dinh", "Phụ cấp cố định", "EARNING", "20", "phu_cap" },
				{ "ot_ngay_thuong", "Làm thêm ngày thường (150%)", "EARNING", "21", "ROUND(luong_cb / (cong_chuan * 8) * gio_ot_thuong * 1.5)" },
				{ "ot_ngay_nghi", "Làm thêm ngày nghỉ tuần (200%)", "EARNING", "22", "ROUND(luong_cb / (cong_chuan * 8) * gio_ot_nghi * 2)" },
				{ "ot_ngay_le", "Làm thêm ngày lễ (300%)", "EARNING", "23", "ROUND(luong_cb / (cong_chuan * 8) * gio_ot_le * 3)" },
				{ "phu_cap_ca_dem", "Phụ cấp làm đêm (30%)", "EARNING", "24", "ROUND(luong_cb / (cong_chuan * 8) * gio_dem * 0.3)" },
				{ "bhxh_nguoi_lao_dong", "BHXH/BHYT/BHTN người lao động", "DEDUCTION", "30", "IF(cong_thuc_te >= 14, ROUND(luong_cb * tl_bhxh_nv), 0)" },
				{ "bhxh_doanh_nghiep", "BHXH/BHYT/BHTN doanh nghiệp đóng", "INFO", "40", "IF(cong_thuc_te >= 14, ROUND(luong_cb * tl_bhxh_dn), 0)" } };
		for (String[] row : template) {
			PayComponent component = components.save(new PayComponent(tenantId, row[0], row[1], row[2], Integer.parseInt(row[3])));
			publish(component, versions.save(new PayComponentVersion(tenantId, component.getId(), 1, row[4], effectiveFrom, access.userId())));
			audit.record(tenantId, AuditEntityTypes.PAYROLL_COMPONENT, component.getId(), AuditActions.CREATED, Set.of("code", "name", "kind", "formula", "effectiveFrom"));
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

	private void publish(PayComponent component, PayComponentVersion version) {
		Set<String> variables = Formula.parse(version.getFormula()).variables();
		events.publishEvent(new FormulaChanged(component.getTenantId(), component.getId(), component.getCode(), component.getName(),
				component.getKind(), component.getSortOrder(), version.getId(), version.getVersion(), version.getFormula(),
				List.copyOf(variables), variables.stream().filter(PayrollVariables::isSystem).toList(), version.getEffectiveFrom(), version.getEffectiveTo(),
				java.time.Instant.now()));
	}

	private ComponentView view(PayComponent c) {
		return new ComponentView(c.getId(), c.getCode(), c.getName(), c.getKind(), c.getSortOrder(),
				versions.findByComponentIdOrderByVersionDesc(c.getId()).stream().sorted(Comparator.comparingInt(PayComponentVersion::getVersion).reversed())
						.map(v -> new VersionView(v.getVersion(), v.getFormula(), v.getEffectiveFrom(), v.getEffectiveTo())).toList());
	}
}
