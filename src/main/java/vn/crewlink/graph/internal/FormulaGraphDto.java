package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

record ComponentStep(String code, String name, String kind, int sortOrder, List<String> dependsOn) {}
record FormulaOrder(LocalDate date, List<ComponentStep> order, List<String> unresolvedReferences) {}
record FormulaCycle(List<String> path) {}
record ImpactedComponent(String code, String name, String kind, int depth) {}
/** Nhóm nhân viên cùng chịu một chính sách thắng: {@code level} là cấp gán (EMPLOYEE/POSITION/ORG_UNIT/TENANT), {@code targetId} là đối tượng được gán. */
record ImpactedGroup(String policyType, UUID policyId, String policyName, String level, UUID targetId, long employees) {}
/**
 * Tác động của việc đổi một thành phần/biến tại ngày {@code date}. {@code scope}: {@code POLICY} khi đích là biến lấy từ chính sách (#87) — khi đó
 * {@code groups} chia nhân viên theo chính sách thắng và {@code employeesAffected} là tổng của chúng; {@code TENANT} khi đích áp cho cả công ty
 * (mọi nhân viên ACTIVE); {@code NONE} khi đích không được công thức nào hiệu lực tại ngày đó dùng (0 nhân viên).
 */
record FormulaImpact(String code, String kind, LocalDate date, List<ImpactedComponent> components, long employeesAffected, String scope,
		String policyType, List<ImpactedGroup> groups) {}
