/**
 * Chính sách (lương, OT, phụ cấp, quỹ phép) gán ở công ty / đơn vị / vị trí / cá nhân theo ngày hiệu lực — nguồn dữ liệu gốc (Postgres).
 * <p>
 * {@link vn.crewlink.policy.PolicyQuery#resolve} là bộ phân giải tham chiếu trên Postgres (chính sách cụ thể nhất kèm nguồn gốc).
 */
@vn.crewlink.platform.RequiredModules({"organization", "employee"})
package vn.crewlink.policy;
