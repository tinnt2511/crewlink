/**
 * Read model đồ thị (Neo4j), đồng bộ một chiều từ Postgres qua domain event
 * (ADR: Postgres là nguồn dữ liệu gốc; Neo4j chỉ phản chiếu, không ghi ngược).
 * <p>
 * {@link vn.crewlink.graph.GraphPermissions} là API công khai duy nhất (khai báo quyền); các endpoint truy vấn
 * (gợi ý thay ca, chuỗi đổi ca vòng, điểm đơn lẻ kỹ năng, gợi ý nhóm/sự kiện) nằm ở {@code graph.internal}.
 */
@vn.crewlink.platform.RequiredModules({"organization", "employee", "roster", "attendance", "iam", "workflow", "payroll", "leave", "policy", "groups", "events"})
package vn.crewlink.graph;
