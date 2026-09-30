# Module: Graph (`vn.crewlink.graph`)

## I. Giới Thiệu & Bối Cảnh Nghiệp Vụ
Module **Graph** đóng vai trò là **Read Model đồ thị** sử dụng cơ sở dữ liệu Neo4j 5 Community:
- **Mục đích**: Tối ưu hóa các truy vấn cấu trúc tổ chức và ma trận nhân sự phức tạp (duyệt cây đệ quy nhiều cấp, tìm tất cả nhân viên cấp dưới trực tiếp/gián tiếp, phân tích quan hệ làm việc tại các công trường).
- **Nguyên tắc**: Đồng bộ **một chiều** và **bất đồng bộ** từ PostgreSQL qua các Domain Event của Spring Modulith. Tuyệt đối không ghi ngược về Postgres.

---

## II. Public API & Giao Tiếp Module
Module `graph` là một consumer thuần túy (chỉ lắng nghe event), **không cung cấp Java API công khai** cho các module khác. Nó chỉ phụ thuộc vào các event ở package gốc của:
- `vn.crewlink.organization.OrgUnitChanged`
- `vn.crewlink.organization.WorkSiteChanged`
- `vn.crewlink.employee.EmployeeAssignmentChanged`

---

## III. Chi Tiết Triển Khai Nội Bộ (`*.internal`)

### 1. Cấu Trúc File:
- `Neo4jConfig.java` & `Neo4jProperties.java`: Thiết lập kết nối Neo4j Bolt Driver (`bolt://localhost:7687`, user `neo4j`, pass `crewlink123`).
- `OrgUnitProjector.java`: Lắng nghe `@ApplicationModuleListener` cho `OrgUnitChanged` và `WorkSiteChanged`.
- `EmployeeAssignmentProjector.java`: Lắng nghe `@ApplicationModuleListener` cho `EmployeeAssignmentChanged`.

### 2. Mô Hình Đồ Thị (Graph Schema):
- **Nodes**:
  - `(:Employee {id, ...})`
  - `(:OrgUnit {id, code, name, tenantId, effectiveFrom, effectiveTo, occurredAt})`
  - `(:WorkSite {id, name, address, lat, lng, radiusM, status, occurredAt})`
- **Relationships**:
  - `(:OrgUnit)-[:PARENT_OF {occurredAt}]->(:OrgUnit)`
  - `(:Employee)-[:ASSIGNED_TO {assignmentId, assignmentType, effectiveFrom, effectiveTo, occurredAt}]->(:OrgUnit)`
  - `(:Employee)-[:WORKS_AT {occurredAt}]->(:WorkSite)`
  - `(:Employee)-[:REPORTS_TO {occurredAt}]->(:Employee)`

### 3. Cơ Chế Idempotent & Sequence Guard (Bảo Đảm Thứ Tự):
Mỗi câu lệnh Cypher `MERGE` đều sử dụng mệnh đề so khớp thời gian:
```cypher
ON MATCH SET
    r.assignmentId = CASE WHEN r.occurredAt < $occurredAt THEN $assignmentId ELSE r.assignmentId END,
    r.effectiveFrom = CASE WHEN r.occurredAt < $occurredAt THEN $effectiveFrom ELSE r.effectiveFrom END,
    r.occurredAt = CASE WHEN r.occurredAt < $occurredAt THEN $occurredAt ELSE r.occurredAt END
```
*Lợi ích*: Nếu sự kiện bị lặp lại hoặc đến muộn hơn so với thứ tự thực tế, trạng thái mới hơn trong Neo4j sẽ không bị ghi đè.

---

## IV. Hướng Dẫn Kiểm Thử

- **Integration Test**: Đã được kiểm tra qua `OrgUnitIntegrationTest` và `EmployeeAssignmentIntegrationTest`.
- Kết nối trực tiếp Neo4j Browser để trực quan hóa đồ thị:
  - URL: `http://localhost:7474`
  - User: `neo4j` / Password: `crewlink123`
  - Query mẫu: `MATCH (n) RETURN n LIMIT 50`

## Phụ thuộc Platform

API dùng chung/settings/upgrade thuộc `vn.crewlink.platform`, thay cho các
package shared/setting/upgrade trước đây. Xem [Platform](../platform/README.md).
