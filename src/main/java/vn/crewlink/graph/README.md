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
- `vn.crewlink.roster.{SkillChanged, LineChanged, EmployeeSkillsChanged, ShiftSlotChanged, SwapWantChanged}`
- `vn.crewlink.attendance.OvertimeMonthChanged`

Public API duy nhất là `GraphPermissions` (khai báo quyền). Các endpoint truy vấn nằm ở `graph.internal`.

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

### 2b. Mô hình roster (issue #58)
- Nodes: `(:Skill {id, tenantId, code, name})`, `(:Line {id, tenantId, code, name})`,
  `(:ShiftSlot {id, tenantId, date, startAt, endAt (epoch giây), hours})`; `Employee` có thêm `tenantId`, `otHours_YYYY_MM`
  (tổng giờ OT từng tháng), `otMonth` + `otHoursMonth` (tháng mới nhất).
- Cạnh: `(:Line)-[:REQUIRES {minLevel}]->(:Skill)`, `(:Employee)-[:HAS_SKILL {level}]->(:Skill)`,
  `(:ShiftSlot)-[:ON]->(:Line)`, `(:Employee)-[:ROSTERED {date}]->(:ShiftSlot)`, `(:Employee)-[:WANTS_SWAP {date, active}]->(:ShiftSlot)`.
- Sequence guard: thuộc tính `at` (epoch nano của `occurredAt`) trên node/cạnh; event cũ hơn bị bỏ qua. Event mang trọn tập
  nên cạnh được **thay thế** (xóa cũ, MERGE mới) → replay không tạo trùng. Node tham chiếu chưa có được MERGE placeholder.
  `WANTS_SWAP` rút nguyện vọng là `active=false` (tombstone) để event cũ đến muộn không làm sống lại.

### 2c. Constraint & index (`GraphConstraints`, chạy khi khởi động, idempotent)
Unique `id` cho `Employee, OrgUnit, WorkSite, Skill, Line, ShiftSlot`; index `Employee(tenantId)`, `ShiftSlot(tenantId, date)`.
**Khác issue #52:** khóa là `id` (UUIDv7 toàn cục), không phải `(tenantId, id)`, vì projector điều động hiện có MERGE theo
`id` và event của chúng không mang `tenantId`. Neo4j không sẵn sàng lúc khởi động chỉ cảnh báo, không chặn ứng dụng.

### 2d. Truy vấn (`/api/graph`, quyền `GRAPH_ROSTER_QUERY`, scope công ty)
| Method | Path | Mô tả |
|---|---|---|
| GET | `/tenants/{t}/roster/slots/{slotId}/replacements?absentEmployeeId&limit=5` | Top người thay: đủ `minLevel` mọi kỹ năng dây chuyền, không trùng ca và nghỉ ≥ `roster.min_rest_hours` so với mọi ca khác, `OT tháng + giờ ca ≤ roster.ot.monthly_cap_hours`, đang ACTIVE. Xếp theo OT tăng dần rồi tổng cấp kỹ năng giảm dần. |
| GET | `/tenants/{t}/roster/swap-cycles?from&to&employeeId&maxLength=4&limit=20` | Chuỗi đổi ca vòng 2–4 người: mỗi người nhận ô ca của người kế tiếp và trả ô ca mình; mọi thành viên phải thỏa kỹ năng, trùng ca/nghỉ giữa ca (không tính ca mình trả), trần OT (chỉ tính phần giờ tăng thêm). |
| GET | `/tenants/{t}/roster/skill-risks` | Kỹ năng "điểm đơn lẻ": `holders`, `lines`, `minQualifiedHolders` (số người đủ cấp ít nhất của một dây chuyền), `betweenness`, `singlePoint` (≤ 1 người đủ cấp). |
| POST | `/reconcile` | `GRAPH_RECONCILE` (ADMIN): chạy đối soát ngay, trả `ReconcileReport`. |

- Topology vòng được liệt kê bằng Cypher (3 pattern cố định cho k=2,3,4; người đầu có `id` nhỏ nhất để mỗi vòng một lần),
  ràng buộc từng người kiểm tra trong Java (`ShiftReplacementService.feasible`).
- **GDS:** Neo4j 5 Community (compose chỉ bật `apoc`) không có GDS, nên `degree` tính bằng Cypher và `betweenness` bằng
  thuật toán Brandes trong ứng dụng trên đồ thị Employee–Skill–Line của tenant.
- OT: `otHours_YYYY_MM` lấy của tháng chứa ô ca; tháng chưa có dữ liệu coi là 0 giờ. Người thay được xem như làm **thêm** toàn bộ giờ ô ca.
- Neo4j lỗi kết nối → `503 Service Unavailable` (`GraphUnavailableException`); chấm công/tính lương không bị ảnh hưởng vì projector chạy
  sau commit và event chưa xử lý được Spring Modulith giữ lại trong `event_publication`.

### 2e. Đối soát đêm (`GraphReconciliationService`)
`@Scheduled` 02:15 (cấu hình `crewlink.graph.reconcile-cron`). So số node (Skill/Line/ShiftSlot) và cạnh
(HAS_SKILL/REQUIRES/ROSTERED/WANTS_SWAP active) với `RosterQuery.snapshot()`, áp lại snapshot (idempotent) rồi xóa node/cạnh dư
có `at` cũ hơn snapshot. **Chưa đối soát** node OrgUnit/WorkSite/Employee vì organization/employee chưa có API snapshot công khai.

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

- **Integration Test**: `OrgUnitIntegrationTest`, `EmployeeAssignmentIntegrationTest` và `RosterGraphIntegrationTest` (gợi ý thay ca, vòng 3 người, điểm đơn lẻ, replay idempotent, đối soát, constraint, 400/401/403/404/409, top 5 ≤ 300 ms trên 2.000 ứng viên).
- **Unit Test**: `ShiftReplacementServiceTest` (ràng buộc kỹ năng/nghỉ giữa ca/OT, betweenness, ánh xạ 503).
- Kết nối trực tiếp Neo4j Browser để trực quan hóa đồ thị:
  - URL: `http://localhost:7474`
  - User: `neo4j` / Password: `crewlink123`
  - Query mẫu: `MATCH (n) RETURN n LIMIT 50`

## Phụ thuộc Platform

API dùng chung/settings/upgrade thuộc `vn.crewlink.platform`, thay cho các
package shared/setting/upgrade trước đây. Xem [Platform](../platform/README.md).
