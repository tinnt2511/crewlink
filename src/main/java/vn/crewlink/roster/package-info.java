/**
 * Kỹ năng, dây chuyền, ô ca và nguyện vọng đổi ca — nguồn dữ liệu gốc (Postgres) cho gợi ý thay ca.
 * <p>
 * Module khác chỉ dùng {@link vn.crewlink.roster.RosterQuery}; module {@code graph} truy vấn gợi ý thay ca và đổi ca vòng trên dữ liệu này.
 */
@vn.crewlink.platform.RequiredModules({"employee"})
package vn.crewlink.roster;
