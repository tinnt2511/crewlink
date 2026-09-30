/**
 * Read model đồ thị (Neo4j), đồng bộ một chiều từ Postgres qua domain event
 * (ADR: Postgres là nguồn dữ liệu gốc; Neo4j chỉ phản chiếu, không ghi ngược).
 */
@vn.crewlink.platform.RequiredModules({"organization", "employee"})
package vn.crewlink.graph;
