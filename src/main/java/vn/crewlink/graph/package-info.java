/**
 * Truy vấn quan hệ nhiều tầng (cây tổ chức, chuỗi người duyệt, phạm vi dữ liệu, ca/kỹ năng, chấm hộ, truy vết dòng lương, đồ thị công thức)
 * bằng SQL/CTE đệ quy đọc thẳng Postgres (nguồn dữ liệu gốc, không có read model riêng nên không có độ trễ đồng bộ).
 * <p>
 * {@link vn.crewlink.graph.GraphPermissions} là API công khai duy nhất (khai báo quyền); các endpoint truy vấn
 * (gợi ý thay ca, chuỗi đổi ca vòng, điểm đơn lẻ kỹ năng, gợi ý nhóm/sự kiện) nằm ở {@code graph.internal}.
 */
@vn.crewlink.platform.RequiredModules({"organization", "employee", "roster", "attendance", "iam", "workflow", "payroll", "leave", "policy", "groups", "events"})
package vn.crewlink.graph;
