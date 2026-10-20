package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;

record ComponentStep(String code, String name, String kind, int sortOrder, List<String> dependsOn) {}
record FormulaOrder(LocalDate date, List<ComponentStep> order, List<String> unresolvedReferences) {}
record FormulaCycle(List<String> path) {}
record ImpactedComponent(String code, String name, String kind, int depth) {}
/**
 * {@code employeesAffected} là số nhân viên ACTIVE của công ty: thành phần lương áp cho cả công ty (chưa có khái niệm chính sách
 * gán thành phần theo nhóm nhân viên, xem issue chính sách), nên {@code scope} luôn là {@code TENANT}.
 */
record FormulaImpact(String code, String kind, List<ImpactedComponent> components, long employeesAffected, String scope) {}
