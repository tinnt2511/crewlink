/**
 * Kỹ năng, dây chuyền, ô ca và nguyện vọng đổi ca — nguồn dữ liệu gốc (Postgres) cho gợi ý thay ca.
 * <p>
 * Mọi thay đổi phát domain event ở package gốc ({@link vn.crewlink.roster.SkillChanged}, ...);
 * module {@code graph} chiếu sang Neo4j. Module khác chỉ dùng {@link vn.crewlink.roster.RosterQuery}.
 */
@vn.crewlink.platform.RequiredModules({"employee"})
package vn.crewlink.roster;
