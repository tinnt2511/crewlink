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
- `vn.crewlink.payroll.FormulaChanged`, `vn.crewlink.workflow.DelegationChanged`, `vn.crewlink.leave.LeaveDecided`, `vn.crewlink.policy.PolicyChanged`, `vn.crewlink.payroll.PayrollRunLocked`
- `vn.crewlink.groups.{GroupMembershipChanged, GroupDeleted}`, `vn.crewlink.events.CalendarEventChanged` (mục 2h)

Public API duy nhất là `GraphPermissions` (khai báo quyền). Các endpoint truy vấn nằm ở `graph.internal`.

---

## III. Chi Tiết Triển Khai Nội Bộ (`*.internal`)

### 1. Cấu Trúc File:
- `Neo4jConfig.java` & `Neo4jProperties.java`: Thiết lập kết nối Neo4j Bolt Driver (`bolt://localhost:7687`, user `neo4j`, pass `crewlink123`).
- `OrgUnitProjector.java`: Lắng nghe `@ApplicationModuleListener` cho `OrgUnitChanged` và `WorkSiteChanged`.
- `EmployeeAssignmentProjector.java`: Lắng nghe `@ApplicationModuleListener` cho `EmployeeAssignmentChanged`.

### 2. Mô Hình Đồ Thị (Graph Schema):
- **Nodes**:
  - `(:Employee {tenantId, id, ...})`
  - `(:OrgUnit {tenantId, id, code, name, effectiveFrom, effectiveTo, at})`
  - `(:WorkSite {tenantId, id, name, address, lat, lng, radiusM, status, at})`
- **Relationships**:
  - `(:OrgUnit)-[:PARENT_OF {versionId, effectiveFrom, effectiveTo, at}]->(:OrgUnit)` — **mỗi phiên bản đơn vị một cạnh** (xem 2c-bis)
  - `(:Employee)-[:ASSIGNED_TO {assignmentId, assignmentType, effectiveFrom, effectiveTo, canceled, at}]->(:OrgUnit)`; lệnh hủy giữ quan hệ lịch sử với `canceled=true`, mọi truy vấn hiệu lực lọc cờ này.
  - `(:Employee)-[:WORKS_AT {at}]->(:WorkSite)`
  - `(:Employee)-[:REPORTS_TO {at}]->(:Employee)`

### 2b. Mô hình roster (issue #58)
- Nodes: `(:Skill {id, tenantId, code, name})`, `(:Line {id, tenantId, code, name})`,
  `(:ShiftSlot {id, tenantId, date, startAt, endAt (epoch giây), hours})`; `Employee` có thêm `tenantId`, `otHours_YYYY_MM`
  (tổng giờ OT từng tháng), `otMonth` + `otHoursMonth` (tháng mới nhất).
- Cạnh: `(:Line)-[:REQUIRES {minLevel}]->(:Skill)`, `(:Employee)-[:HAS_SKILL {level}]->(:Skill)`,
  `(:ShiftSlot)-[:ON]->(:Line)`, `(:Employee)-[:ROSTERED {date}]->(:ShiftSlot)`, `(:Employee)-[:WANTS_SWAP {date, active}]->(:ShiftSlot)`.
- Sequence guard: thuộc tính `at` (epoch nano của `occurredAt`) trên node/cạnh; event cũ hơn bị bỏ qua. Event mang trọn tập
  nên cạnh được **thay thế** (xóa cũ, MERGE mới) → replay không tạo trùng. Node tham chiếu chưa có được MERGE placeholder.
  `WANTS_SWAP` rút nguyện vọng là `active=false` (tombstone) để event cũ đến muộn không làm sống lại.

### 2c. Khóa tenant, constraint & backfill (`GraphConstraints`, `GraphKeys`)
- Mọi node `Employee, OrgUnit, WorkSite, Skill, Line, ShiftSlot` khóa theo **`(tenantId, id)`**: constraint unique nhiều thuộc tính
  (kiểm chứng trên `neo4j:5-community`: cùng `id` khác tenant được phép, trùng cả hai bị từ chối) + index `id` đơn để tra cứu.
  Constraint cũ `*_id` (chỉ theo `id`) bị bỏ. Mọi projector MERGE theo `{tenantId, id}`, nên `EmployeeAssignmentChanged` nay mang `tenantId`
  (event lưu từ bản cũ có `tenantId = null` bị bỏ qua có cảnh báo, đối soát sẽ sửa).
- **Guard thống nhất**: mọi node/cạnh dùng `at` (epoch nano của `occurredAt`, so sánh số), kể cả OrgUnit/WorkSite/ASSIGNED_TO/WORKS_AT/REPORTS_TO/PARENT_OF
  trước đây dùng chuỗi ISO `occurredAt`.
- **Backfill khi khởi động** (trước khi tạo constraint, idempotent): đổi `occurredAt` → `at`; gán `tenantId` cho Employee/OrgUnit cũ từ node lân cận
  (`ASSIGNED_TO`, `PARENT_OF`, `WORKS_AT`). Constraint nhiều thuộc tính chỉ có hiệu lực khi mọi thuộc tính khác null, nên node cũ không suy ra được
  tenant được **adopt** (gán tenant) ngay khi có event mới (`GraphKeys.adopt`) trước khi MERGE — không sinh bản sao.
- Index: `Employee(tenantId)`, `ShiftSlot(tenantId, date)`. Neo4j chưa sẵn sàng lúc khởi động chỉ cảnh báo.

### 2c-bis. Cây tổ chức theo hiệu lực (issue #84)
- **Mỗi phiên bản đơn vị một cạnh cha** `(:OrgUnit)-[:PARENT_OF {versionId, effectiveFrom, effectiveTo}]->(:OrgUnit)` (không có cạnh nếu phiên bản không có cha) và **một cạnh trưởng** `(:Employee)-[:MANAGES {versionId, effectiveFrom, effectiveTo}]->(:OrgUnit)`
  (nếu có trưởng). Đổi cha/trưởng **đóng** cạnh cũ (`effectiveTo` = ngày hiệu lực của phiên bản mới) thay vì xóa; một người làm trưởng hai giai đoạn rời nhau là hai cạnh, không bị gộp thành một khoảng liên tục.
- **Event đến sai thứ tự:** sau mỗi `OrgUnitChanged`, cạnh còn mở nào đã có cạnh mới hơn (theo `effectiveFrom`, hòa thì theo `at`) được đóng tại ngày của cạnh mới hơn kế tiếp; phiên bản mới không có cha/trưởng cũng đóng cạnh cũ. Event cũ chưa mang `versionId` dùng khóa `v:{effectiveFrom}`.
- **Truy vấn theo ngày:** người duyệt (`ApproverChainService`) và chính sách (`PolicyResolutionService`) chỉ đi qua cạnh `PARENT_OF` có hiệu lực tại ngày tra cứu; phạm vi (`ScopeService`) tính giao của khoảng ngày cần xem, thời gian quản lý, mọi cạnh cha trên đường từ gốc và thời gian điều động.
- **Đối soát:** `OrganizationQuery.orgUnitVersionSnapshot` trả TOÀN BỘ lịch sử phiên bản; khóa so sánh `PARENT_OF:cha>con>versionId`, `MANAGES:trưởng>đơn vị>versionId`; cạnh không còn trong Postgres bị dọn như các cạnh tổ chức khác.
- **Backfill dữ liệu cũ khi khởi động** (`GraphConstraints`): cạnh `PARENT_OF` cũ (chưa có phiên bản) được gán `versionId = 'legacy'`, `effectiveFrom = '0001-01-01'`, mở (coi là đang hiệu lực từ đầu); cạnh `MANAGES` cũ gán `versionId = 'legacy'`, giữ khoảng sẵn có. Lần đối soát tiếp theo dựng lại lịch sử đầy đủ rồi dọn cạnh `legacy`.

### 2d. Truy vấn (`/api/graph`, quyền `GRAPH_ROSTER_QUERY`, scope công ty)
| Method | Path | Mô tả |
|---|---|---|
| GET | `/tenants/{t}/roster/slots/{slotId}/replacements?absentEmployeeId&limit=5` | Top người thay: đủ `minLevel` mọi kỹ năng dây chuyền, không trùng ca và nghỉ ≥ `roster.min_rest_hours` so với mọi ca khác, `OT tháng + giờ ca ≤ roster.ot.monthly_cap_hours`, đang ACTIVE. Xếp theo OT tăng dần rồi tổng cấp kỹ năng giảm dần. |
| GET | `/tenants/{t}/roster/swap-cycles?from&to&employeeId&maxLength=4&limit=20` | Chuỗi đổi ca vòng 2–4 người: mỗi người nhận ô ca của người kế tiếp và trả ô ca mình; mọi thành viên phải thỏa kỹ năng, trùng ca/nghỉ giữa ca (không tính ca mình trả), trần OT (chỉ tính phần giờ tăng thêm). |
| GET | `/tenants/{t}/roster/skill-risks` | Kỹ năng "điểm đơn lẻ": `holders`, `lines`, `minQualifiedHolders` (số người đủ cấp ít nhất của một dây chuyền), `betweenness`, `singlePoint` (≤ 1 người đủ cấp). |
| GET | `/tenants/{t}/roster/cross-training` | Gợi ý đào tạo chéo: người đã đủ mọi kỹ năng còn lại của một dây chuyền và chỉ thiếu đúng một cấp ở một kỹ năng; kỹ năng `singlePoint` xếp trước. Chỉ tính người ACTIVE. |
| GET | `/tenants/{t}/roster/shortages?from&to` | Dự báo thiếu người theo ca (tối đa 63 ngày): ô ca có `minMembers` > 0 mà số người xếp trừ người nghỉ phép đã duyệt (loại làm vắng cả ngày) hoặc không còn ACTIVE vẫn thấp hơn mức tối thiểu. Chỉ dùng dữ liệu Postgres (`RosterQuery`, `LeaveQuery`), không phụ thuộc độ trễ Neo4j. |
| POST | `/reconcile?tenantId=` | `GRAPH_RECONCILE` (ADMIN): đối soát một công ty (hoặc mọi công ty khi bỏ `tenantId`), trả `ReconcileReport` (xem mục 2e). |
| POST | `/tenants/{tenantId}/lineage-backfill?maxRuns=20` | `GRAPH_RECONCILE` (COMPANY): backfill đồ thị truy vết cho kỳ lương `LOCKED` chưa đủ dòng trong Neo4j (xem mục 2d-septies). `maxRuns` 1–500, ngoài khoảng → 400; đang chạy → 409. |
| GET | `/tenants/{tenantId}/lineage-backfill` | `GRAPH_RECONCILE`: tiến độ lần backfill gần nhất (`state` RUNNING/DONE/FAILED, `totalRuns`, `doneRuns`, `currentRunId`); 404 nếu chưa chạy. |

- Topology vòng được liệt kê bằng Cypher (3 pattern cố định cho k=2,3,4; người đầu có `id` nhỏ nhất để mỗi vòng một lần),
  ràng buộc từng người kiểm tra trong Java (`ShiftReplacementService.feasible`).
- **GDS:** Neo4j 5 Community (compose chỉ bật `apoc`) không có GDS, nên `degree` tính bằng Cypher và `betweenness` bằng
  thuật toán Brandes trong ứng dụng trên đồ thị Employee–Skill–Line của tenant.
- OT: `otHours_YYYY_MM` lấy của tháng chứa ô ca; tháng chưa có dữ liệu coi là 0 giờ. Người thay được xem như làm **thêm** toàn bộ giờ ô ca.
- Neo4j lỗi kết nối → `503 Service Unavailable` (`GraphUnavailableException`); chấm công/tính lương không bị ảnh hưởng vì projector chạy
  sau commit và event chưa xử lý được Spring Modulith giữ lại trong `event_publication`.

### 2d-bis. Chuỗi người duyệt động (issue #53)
`GET /api/graph/tenants/{t}/approvers?employeeId&date=&levels=3` (quyền `GRAPH_APPROVER_QUERY`, scope công ty; `date` mặc định hôm nay, `levels` 1..10).
Trả `ApproverChain{orgUnitId, approvers[{level, orgUnitName, approverEmployeeId, code, fullName, managerEmployeeId, delegated, delegationId}]}`.
- Đơn vị của người đề nghị = `ASSIGNED_TO` có hiệu lực tại ngày (điều chuyển tạm → đơn vị nhận). Đi lên bằng `PARENT_OF*0..12`, lấy trưởng
  `MANAGES` có hiệu lực tại ngày. Đơn vị không có trưởng → leo lên cấp cha kế tiếp.
- Người đề nghị là trưởng thì không tự duyệt (bỏ qua cấp đó). Mỗi người xuất hiện một lần. Nhân viên không ACTIVE bị loại.
- Trưởng có ủy quyền đang hiệu lực (`DELEGATES_TO.active`, `[from, to)`) → người được ủy quyền duyệt thay (phải ACTIVE, không nghỉ, không phải người
  đề nghị); trưởng đang nghỉ (`ON_LEAVE` active, `[from, to]`) mà không có người thay dùng được → bị bỏ qua; ủy quyền không dùng được và trưởng không nghỉ → trưởng.
- Khoảng hiệu lực của điều động, trưởng đơn vị, ủy quyền là nửa mở `[from, to)` (khớp Postgres); kỳ nghỉ đóng `[from, to]`.
- Cây tổ chức đi theo đúng ngày (`PARENT_OF` và `MANAGES` theo phiên bản, xem 2c-bis); `ASSIGNED_TO` có một cạnh cho mỗi điều động (khóa `assignmentId`) nên lịch sử đầy đủ, kể cả quay lại cùng đơn vị.
- Dữ liệu mới được chiếu cho việc này: `MANAGES` (từ `OrgUnitChanged.headEmployeeId`; đổi trưởng đóng trưởng cũ), đóng `ASSIGNED_TO` đang mở khi có điều động
  mới (service không phát event cho bản ghi bị đóng), `ON_LEAVE`→`LeavePeriod` (từ `LeaveDecided`, chỉ `LeaveKinds.ABSENCE`; từ chối/hủy → `active=false`).
  Đối soát phủ `MANAGES` (lịch sử trưởng từ `OrganizationQuery.headSnapshot()`).
- Hiệu năng (test `ApproverChainIntegrationTest`): chuỗi 5 cấp trên cây 781 đơn vị / 5.000 nhân viên, p95 ≤ 50 ms (đo cả HTTP + JWT).

### 2d-ter. Phạm vi dữ liệu theo cây tổ chức (issue #54)
- **API công khai:** `vn.crewlink.graph.ScopeQuery.employeesManagedBy(tenantId, managerEmployeeId, from, to)` → `Set<UUID>` mã nhân viên trong phạm vi. Module khác
  lọc dữ liệu của mình bằng `WHERE employee_id = ANY (?)`; Neo4j không lưu dữ liệu công/lương. Neo4j lỗi → `GraphUnavailableException` (public): bên gọi phải **từ chối**, không cấp quyền rộng.
- **Thuật toán (một Cypher):** các đơn vị người này quản lý (`MANAGES`) trong khoảng ngày → mọi đơn vị cháu (`PARENT_OF*0..12`) → nhân viên có `ASSIGNED_TO` trùng khoảng
  ngày. Một nhân viên chỉ thuộc phạm vi khi bốn khoảng — ngày cần xem, thời gian quản lý, **mọi cạnh cha trên đường từ gốc tới đơn vị** và thời gian điều động — cùng giao nhau, nửa mở `[from, to)`; nên người điều chuyển tạm
  chỉ xuất hiện ở đơn vị nhận trong đúng khoảng điều chuyển và người đã chuyển đi biến mất sau ngày chuyển. `ASSIGNED_TO` có một cạnh cho mỗi điều động (khóa `assignmentId`).
  Cây tổ chức theo đúng ngày: nhân viên của một đơn vị chỉ thuộc phạm vi trong khoảng mà đường cha từ gốc tới đơn vị đó còn hiệu lực. `from`/`to` bao gồm hai đầu, tối đa 367 ngày.
- **Cache Redis** `graph:scope:{tenant}:v{ver}:{manager}:{from}:{to}`, TTL `crewlink.graph.scope-cache-ttl` (mặc định `PT10S`). Vô hiệu hóa theo tenant bằng `INCR graph:scope:ver:{tenant}` ngay sau khi
  projector `OrgUnitChanged`/`EmployeeAssignmentChanged` (và đối soát) ghi xong Neo4j. Redis lỗi → bỏ qua cache (degrade). TTL 10 giây là lưới an toàn cho tiêu chí "đổi cây có hiệu lực ≤ 10 giây" kể cả khi lúc vô hiệu hóa Redis lỗi.
- **REST** (`/api/graph/tenants/{t}/scope`): `GET ?managerEmployeeId&from&to` (`GRAPH_SCOPE_QUERY`, ADMIN/HR, scope công ty) và `GET /me?from&to` (`GRAPH_SCOPE_SELF`, nhân viên gắn với tài khoản).
- **Đã nối vào chấm công, nghỉ phép, lương (issue #85):** `attendance`, `leave`, `payroll`, `salary` không import `graph` (graph đã phụ thuộc ngược vào chúng qua event) mà dùng cổng `iam.ManagedEmployees`;
  `graph.internal.GraphManagedEmployees` cài đặt bằng `ScopeQuery` và đổi `GraphUnavailableException` thành `iam.ScopeUnavailableException` (HTTP 503 do `iam.internal.security.ScopeUnavailableHandler`). Chi tiết ở README module `iam`.
  Test: `ManagerScopeIntegrationTest` (quản lý không thấy nhân viên ngoài cây con; điều chuyển tạm chỉ hiện trong đúng khoảng; Neo4j lỗi → 503, COMPANY/SELF không bị ảnh hưởng).

### 2d-quater. Đồ thị công thức lương (issue #56)
`/api/graph/tenants/{t}/payroll` (quyền `GRAPH_PAYROLL_QUERY`, ADMIN/HR, scope công ty):
- `GET /order?date=` — thứ tự tính các thành phần cho phiên bản **hiệu lực tại ngày** (mặc định hôm nay): đúng thuật toán của engine (DFS hậu thứ tự theo `sortOrder, code`, phụ thuộc theo thứ tự biến trong công thức),
  nên khớp `payroll.PayrollComponentOrder.evaluationOrder` từng vị trí (test so sánh trên bộ mẫu chuẩn và trên công thức đổi phiên bản theo ngày). Trả thêm `unresolvedReferences`
  (biến không phải thành phần hiệu lực cũng không phải biến hệ thống đã biết). Có vòng → 409 kèm đường đi.
- `GET /cycles?date=` — (ngày mặc định hôm nay) các vòng phụ thuộc đang có trong đồ thị (tối đa 5, mỗi vòng là một đường đi khép kín). Rỗng nghĩa là DAG.
- `GET /impact?code=&date=` — `code` là mã thành phần hoặc biến hệ thống; `date` (mặc định hôm nay, sai định dạng → 400): các thành phần phụ thuộc trực tiếp/gián tiếp (kèm cấp `depth`) dựng từ **phiên bản công thức hiệu lực tại ngày** (như `order`) và số nhân viên bị ảnh hưởng (#88):
  `scope = POLICY` khi `code` là biến lấy từ chính sách (`PayrollPolicyVariables`, #87) — `groups[]` chia nhân viên ACTIVE theo chính sách thắng và cấp gán (`policyName, level, targetId, employees`, nguồn Postgres qua `PolicyQuery.resolveAll`, cùng bộ phân giải với engine), `employeesAffected` là tổng (nhân viên không có chính sách không nhận giá trị nên không tính);
  `scope = TENANT` khi đích áp cho cả công ty (mọi nhân viên ACTIVE); `scope = NONE` (0 nhân viên) khi không công thức nào hiệu lực tại ngày đó dùng đích.
- **Chặn lưu vòng lặp nằm ở payroll** (`ComponentService.validateFormula`, trả 400 kèm đường đi `a → b → a`), không phải ở Neo4j: Postgres là nguồn gốc và cấu hình lương không được hỏng khi
  Neo4j lỗi hay trễ. Đồ thị là phân tích/kiểm tra trên read model.
- Mô hình: `(:PayComponent {code, name, kind, sortOrder, version, refs})`, `(:FormulaVersion)-[:OF]->(:PayComponent)`, `(:PayComponent)-[:DEPENDS_ON]->(:PayComponent|:Variable)` theo phiên bản mới nhất,
  `(:Variable {id = code})` cho biến hệ thống (event `FormulaChanged` mang `systemVariables`, `sortOrder`).
- Duyệt đồ thị làm trong Java (O(V+E)), Cypher chỉ nạp cạnh/phiên bản: duyệt đường đi không giới hạn bằng Cypher nổ tổ hợp trên đồ thị dạng kim cương (test: 300 thành phần, mỗi cái phụ thuộc 3 cái trước, `impact` và `order` ≤ 1 giây).
- `impact`/`cycles`/`order` đều dựng từ `refs` của `FormulaVersion` hiệu lực tại ngày (không dùng cạnh `DEPENDS_ON` của phiên bản mới nhất). Test: `FormulaGraphIntegrationTest.impactOfAPolicyVariableIsSplitByPolicyGroupAndFollowsTheDate` đối chiếu tập thành phần với `PayrollComponentOrder` theo từng ngày.
- Frontend: tab "Phân tích tác động" ở trang Bảng lương (crewlink-web): chọn ngày, hiện nhóm nhân viên bị ảnh hưởng.

### 2d-quinquies. Chính sách theo cấp (issue #57, #78)
`GET /api/graph/tenants/{t}/policies/resolve?employeeId&type&date=` (`GRAPH_POLICY_QUERY`, ADMIN/HR): chính sách cụ thể nhất — cá nhân > vị trí > đơn vị gần nhất (đi lên `PARENT_OF`) > công ty —

`GET /api/graph/tenants/{t}/policies/coverage?type&date=` (`GRAPH_POLICY_QUERY`, ADMIN/HR): phủ chính sách một loại tại một ngày — số nhân viên ACTIVE theo cấp của chính sách thắng (`byLevel`: EMPLOYEE, POSITION, ORG_UNIT, TENANT), số người chưa có chính sách nào (`uncovered`) và tối đa 200 mã trong `uncoveredEmployeeIds`. Tính bằng ba truy vấn hàng loạt, cùng thứ tự ưu tiên với `resolve`.

`GET /api/graph/tenants/{t}/org/succession?date=&leaveWithinDays=30` (`GRAPH_SCOPE_QUERY`, ADMIN/HR, phạm vi công ty): rủi ro kế nhiệm quản lý — đơn vị không có trưởng (`NO_HEAD`), trưởng không còn ACTIVE (`HEAD_INACTIVE`) hoặc trưởng có nghỉ phép đã duyệt trong `leaveWithinDays` ngày tới (`HEAD_ON_LEAVE`, kèm `leaveFrom`/`leaveTo`). Mỗi dòng có tối đa 5 ứng viên: trưởng các đơn vị con trực tiếp trước (`CHILD_UNIT_HEAD`), rồi thành viên đơn vị theo ngày vào làm cũ nhất (`MEMBER`). Đồ thị chưa lưu cấp bậc hay ngày nghỉ việc dự kiến nên đây chỉ là gợi ý.

`GET /api/graph/tenants/{t}/org/units/{unitId}/simulate-move?newParentId=&date=` (`GRAPH_SCOPE_QUERY`, chỉ đọc): mô phỏng chuyển đơn vị sang đơn vị cha mới (bỏ `newParentId` = đưa lên gốc). Trả số đơn vị và nhân viên bị chuyển, danh sách trưởng sẽ **mất** (`losing`) và **được thêm** (`gaining`) phạm vi nhìn thấy nhóm này, kèm đơn vị tổ tiên gây ra thay đổi. Từ chối (400) khi chuyển vào chính nó hoặc đơn vị con. Chưa tính chuỗi người duyệt, chính sách gán theo đơn vị hay quyền theo vai trò. Truy vấn Cypher chưa chạy với Neo4j thật; logic tính đã có unit test.
kèm `candidates` (mọi lượt gán hiệu lực, cụ thể nhất trước) với `level`, `targetId`, `depth`, `assignmentId`, `effectiveFrom/To` làm nguồn gốc. 404 nếu không có chính sách nào.
- Mô hình: `(:Policy)-[:APPLIES_TO {assignmentId, level, effectiveFrom, effectiveTo}]->(:Employee|:Position|:OrgUnit|:Company)`, `(:Employee)-[:HOLDS {assignmentId, effectiveFrom, effectiveTo}]->(:Position)`.
  `PolicyChanged` mang trạng thái đầy đủ nên cạnh được thay thế cả tập; `HOLDS` một cạnh cho mỗi điều động như `ASSIGNED_TO` (điều động mới đóng cạnh đang mở).
- **Khớp bộ phân giải tham chiếu:** `policy.PolicyQuery.resolve` (Postgres) và API này cho cùng kết quả — test so sánh 180 tổ hợp (nhân viên × loại × ngày) trên dữ liệu ngẫu nhiên và trên kịch bản gỡ dần từng cấp.
  "Engine lương" hiện không dùng chính sách nên chuẩn đối chiếu là bộ phân giải Postgres này.
- Cây tổ chức đi theo đúng ngày cả ở đồ thị lẫn Postgres (`parentAt`), nên hai bên khớp kể cả khi cây đã đổi giữa các ngày được so sánh (test `OrgTreeHistoryIntegrationTest`).
- Đối soát phủ `Policy`, `APPLIES_TO` và `HOLDS` (`PolicyQuery.snapshot()`, `AssignmentState.positionId`).

### 2d-sexies. Truy vết dòng lương (issue #59)
- **Dựng khi khóa kỳ lương** (`LineageProjector`, nghe `PayrollRunLocked`; kỳ khóa và bảng công đã chốt bất biến nên ghi một lần, MERGE nên replay an toàn; tuần tự hóa theo tenant bằng `GraphLock`
  cùng `PayrollProjector` vì dòng lương và phiên bản công thức được chiếu bởi hai transaction độc lập): `(:PayslipLine)-[:IN_RUN]->(:PayrollRun)`, `-[:USES_FORMULA]->(:FormulaVersion)`,
  `-[:FROM_SNAPSHOT]->(:TimesheetSnapshot)-[:AGGREGATES]->(:DailyAttendance)-[:DERIVED_FROM]->(:PunchLog|:Request|:Roster)`, `(:Adjustment)-[:CORRECTS]->(:DailyAttendance)`, `-[:SETTLED_IN]->(:PayrollRun)`.
  `USES_FORMULA` còn được nối khi event `FormulaChanged` tới sau lúc khóa; khi đọc, nếu chưa có cạnh thì tra theo (mã thành phần, phiên bản).
- **Chỉ lưu khóa tham chiếu và nhãn** (mã, ngày, loại, hướng/nguồn log), tuyệt đối không số tiền, giá trị đầu vào hay số phút công: test kiểm danh sách thuộc tính cho phép của từng nhãn và không có thuộc tính số thực nào.
- **Nguồn dữ liệu (không đọc bảng của module khác):** `payroll.PayrollLineageQuery` (khóa dòng lương + cờ `usesAttendance`, tính bắc cầu trong phiếu, cùng hồ sơ lương/tham số pháp lý đã dùng) và `attendance.AttendanceLineageQuery`.
- **Ghi lại, không chỉ dựng lại (#93):** engine công ghi tập log/đơn/phân ca/điều chỉnh đã dùng cho từng ngày (`attendance_daily_sources`) và `AttendanceLineageQuery.month` đọc bản đã ghi (`origin = RECORDED`); tháng chốt trước đó được backfill bằng cách dựng lại bằng đúng hàm cửa sổ ngày của engine công
  (`DailyCalculator.window`) và gắn nhãn `DERIVED` ("suy ra"). `AttendanceLineageQuery.rebuild` giữ đường dựng lại thuần để đối chiếu drift. `SETTLED_IN` suy ra từ quy tắc "điều chỉnh của tháng đã chốt được
  quyết toán ở kỳ lương khóa của tháng đó": hệ thống không cho nhập/hủy log sau khi chốt công nên không có điều chỉnh muộn.
- **Khối lượng:** nút log/đơn chỉ được tạo cho tháng của kỳ đã khóa (không phải mọi log), ghi theo lô 100 nhân viên. Việc này **khác** #77 (cạnh `PUNCHED_AT` gộp cho toàn bộ log, phục vụ phát hiện gian lận): hai issue không mâu thuẫn vì #77 không tạo nút cho từng log.
- **API** (`/api/graph/tenants/{t}`): `GET /payslip-lines/{lineId}/lineage?depth=1..3` (`GRAPH_LINEAGE_QUERY`, ADMIN/HR; tầng 1 công thức + bảng công, 2 thêm ngày công, 3 thêm log/đơn/phân ca);
  `GET /me/payslip-lines/{lineId}/lineage` (`GRAPH_LINEAGE_SELF`, chỉ dòng của chính mình — "Vì sao?" ở app nhân viên); `GET /attendance/affected-runs?adjustmentId=` hoặc `?employeeId&date=` (`GRAPH_LINEAGE_QUERY`):
  chỉnh sửa/ngày công ảnh hưởng tới kỳ lương nào (kèm mã các dòng lương), rỗng nếu tháng đó chưa có kỳ lương khóa.
- **Hồ sơ lương và tham số pháp lý (#94):** nút `(:SalaryRecord {id, effectiveFrom})` và `(:LegalParameter {id, code, effectiveFrom})` (chỉ khóa, mã và ngày hiệu lực — không số tiền, không tỷ lệ), cạnh `(:PayslipLine)-[:USES_INPUT {variable, origin}]->(...)` với `variable` là biến/hàm công thức đã lấy đầu vào đó (`luong_cb`, `phu_cap`, `tl_bhxh_nv`, `tl_bhxh_dn`, `THUE_LUY_TIEN`). Tầng 1 của API trả thêm các nút này; `detail.variables` gộp mọi biến lấy từ cùng một bản ghi. `origin` = `RECORDED` (engine lương ghi lại) hoặc `DERIVED` (kỳ khóa trước V71, dựng lại theo bản ghi hiệu lực cuối kỳ). Ngày công mang `origin` tương tự (#93).
- **Phạm vi truy vết:** dòng không dùng biến bảng công chỉ có nhánh công thức và nhánh hồ sơ lương/tham số pháp lý của nó. Đối soát đêm chưa phủ nhóm nút này (kỳ khóa bất biến, dựng lại bằng cách phát lại `PayrollRunLocked`).
- Hiệu năng (test `PayslipLineageIntegrationTest`): truy vết một dòng trên đồ thị ~36.000 nút của một tháng 300 nhân viên, p95 ≤ 500 ms (đo cả HTTP + JWT).

### 2d-septies. Backfill truy vết kỳ lương đã khóa (issue #92) — `LineageBackfillService`
- Kỳ khóa **trước** khi có truy vết không có node trong đồ thị nên "Vì sao?" báo 404. `POST /api/graph/tenants/{tenantId}/lineage-backfill` duyệt kỳ `LOCKED` có số dòng trong Neo4j ít hơn Postgres (chưa có node `PayrollRun` hoặc dựng dở), kỳ cũ nhất trước, và dựng bằng đúng `LineageProjector.rebuildRun` (MERGE, idempotent; chạy lại không nhân đôi).
- **Theo lô, chạy lại được:** mỗi lần tối đa `maxRuns` kỳ (mặc định 20), báo `remainingRuns` để gọi tiếp; bên trong mỗi kỳ ghi theo lô 100 nhân viên/transaction Neo4j. Mỗi công ty chỉ một backfill một lúc (409 nếu trùng). Chỉ đọc Postgres (kỳ khóa bất biến, không giữ transaction), nên không chặn luồng chạy lương. Tiến độ xem qua `GET` cùng đường dẫn (trong bộ nhớ) và log.
- **Chỉ tháng bảng công đã chốt:** kỳ có dòng dùng bảng công mà tháng chưa chốt bị bỏ qua (`outcome = MONTH_NOT_CLOSED`, vẫn tính vào `remainingRuns`) chứ không dựng nửa vời.
- **Báo cáo:** `lockedRuns`, `pendingBefore`, `rebuiltRuns`, `skippedRuns`, `lines` (số dòng lương đã dựng), `untraceableLines` (dòng chưa truy được đầy đủ: thiếu `USES_FORMULA`, hoặc dùng bảng công mà thiếu `FROM_SNAPSHOT`) kèm kết quả từng kỳ. Dòng thiếu công thức thường do phiên bản công thức chưa được chiếu — chạy `POST /reconcile` rồi backfill lại.
- Đối soát đêm (2e) vẫn tự dựng lại kỳ thiếu dòng; backfill là đường chạy có kiểm soát, có tiến độ và báo cáo cho lần triển khai đầu.
- Test: `PayslipLineageIntegrationTest` (kỳ khóa bằng SQL thẳng không qua event → backfill → 100% dòng truy được, chạy lại và phát lại event không nhân đôi, tháng chưa chốt bị bỏ qua, 400/401/403/404).

### 2e. Đối soát (`GraphReconciliationService`) — theo từng công ty
- **Chạy theo từng tenant:** `@Scheduled` 02:15 (`crewlink.graph.reconcile-cron`) lần lượt từng công ty (lỗi của một công ty được ghi log và không chặn các công ty còn lại; Neo4j không khả dụng thì dừng cả đêm).
  `POST /api/graph/reconcile?tenantId=` (`GRAPH_RECONCILE`) đối soát một công ty (cần quyền COMPANY của công ty đó); bỏ `tenantId` thì chạy mọi công ty tuần tự và trả báo cáo tổng kèm `tenants[]`.
  Mọi snapshot Postgres và mọi truy vấn/prune Neo4j đều lọc theo `tenantId`, nên snapshot nhỏ và không công ty nào bị đụng khi đối soát công ty khác.
- **Quy trình mỗi công ty:**
  1. Dựng **tập khóa** node/cạnh từ snapshot Postgres và tập khóa tương ứng trong Neo4j; `driftBefore` = kích thước hiệu đối xứng (không bù trừ số lượng) + node Employee mồ côi + chênh lệch số dòng truy vết.
  2. Áp lại snapshot bằng chính logic projector (idempotent), rồi xóa node/cạnh dư có `at` **cũ hơn mốc snapshot** — thứ do event mới hơn tạo ra trong lúc đối soát không bị xóa nhầm.
- **Phủ:** Skill, Line, ShiftSlot, OrgUnit, WorkSite, Policy, PayComponent, FormulaVersion, Variable; HAS_SKILL, REQUIRES, ROSTERED, WANTS_SWAP (active), PARENT_OF, MANAGES, ASSIGNED_TO, WORKS_AT, REPORTS_TO, HOLDS, APPLIES_TO,
  OF, DEPENDS_ON (theo phiên bản mới nhất), DELEGATES_TO (kèm trạng thái thu hồi `active`), ON_LEAVE (đang hiệu lực); node Employee mồ côi.
  Snapshot đến từ API công khai chỉ đọc: `PayrollGraphSnapshot.formulas` (mọi phiên bản công thức dạng `FormulaChanged`), `workflow.DelegationQuery.snapshot` (kể cả đã thu hồi), `LeaveQuery.absenceSnapshot`
  (đơn nghỉ cả ngày đã duyệt dạng `LeaveDecided`). Ủy quyền mà tài khoản không gắn nhân viên không được kỳ vọng (projector bỏ qua). Kỳ nghỉ mồ côi (không còn đơn) bị gỡ, kể cả node `LeavePeriod`; tombstone `active=false` của đơn bị từ chối giữ nguyên.
- **Đồ thị truy vết dòng lương** (kỳ khóa bất biến): so số dòng phiếu lương của từng kỳ khóa giữa Postgres (`PayrollGraphSnapshot.lockedRunLineCounts`) và Neo4j; kỳ **thiếu** dòng được dựng lại bằng `LineageProjector.rebuildRun`
  (chính là cách backfill cho kỳ khóa trước khi có tính năng truy vết). Phần **dư** chỉ được đếm là lệch, không tự xóa (node truy vết không có `at` để phân biệt với thứ vừa dựng lúc khóa kỳ). Các tầng sâu hơn (ngày công, log, đơn) được dựng lại cùng kỳ chứ không so từng khóa.
- Node Employee thiếu trong Neo4j không tính lệch vì node chỉ sinh khi nhân viên xuất hiện trong một quan hệ. Chưa đo "0 lệch" trên dữ liệu staging (cần môi trường thật).

### 2f. Event thanh toán & ủy quyền
- `payroll.FormulaChanged` → `PayrollProjector`: `(:FormulaVersion {version, formula, refs, effectiveFrom, effectiveTo})-[:OF]->(:PayComponent {code, name, kind, version, refs})`
  và `(:PayComponent)-[:DEPENDS_ON]->(:PayComponent)` theo biến của phiên bản mới nhất (cho phát hiện vòng lặp/phân tích tác động ở #56).
  Cạnh dựng từ cả hai phía nên transaction được tuần tự hóa theo tenant qua node `(:GraphLock {id: tenantId})` (hai transaction đồng thời
  sẽ không thấy dữ liệu chưa commit của nhau và cùng bỏ lỡ cạnh). Thêm phiên bản mới phát thêm event cho phiên bản cũ vừa đóng hiệu lực.
- `workflow.DelegationChanged` → `DelegationProjector`: `(:Employee)-[:DELEGATES_TO {delegationId, effectiveFrom, effectiveTo, active}]->(:Employee)`.
  Event theo user nên quy về nhân viên qua `iam.UserDirectory.employeesOfUsers`; user không gắn nhân viên thì bỏ qua (có log). Thu hồi giữ cạnh với `active=false`.
- **Chưa làm:** `PolicyChanged` (chưa có aggregate chính sách; thuộc #57) và `PunchLogReceived` (`AttendancePunchAccepted` cố ý không mang
  thiết bị/GPS, chưa có cột thiết bị trên log chấm công; thuộc #55).

### 2g. Độ trễ đồng bộ (`GET /api/graph/sync-latency?minutes=60` hoặc `?from=YYYY-MM-DD&to=YYYY-MM-DD`, `GRAPH_RECONCILE`)
Lọc theo ngày: `from`/`to` phải đi cùng nhau, tính cả hai đầu theo múi giờ máy chủ, tối đa 366 ngày; khi có thì bỏ qua `minutes` và kết quả trả thêm `from`/`to`.
p50/p95/max của `completion_date − publication_date` trong outbox `event_publication` cho listener thuộc module graph, kèm số publication chưa
hoàn tất. Test `GraphSyncIntegrationTest` bắn 50 event và khẳng định p95 ≤ 5 giây.

### 2h. Nhóm, sự kiện và gợi ý (GRP-08, EVT-09)
- **Mô hình:** `(:Group {tenantId, id})`, `(:Event {tenantId, id, groupId, audience, type, status})`, `(:Employee)-[:MEMBER_OF {role}]->(:Group)`,
  `(:Group)-[:HOSTS]->(:Event)`, `(:Employee)-[:ATTENDS {going, checkedIn}]->(:Event)` (`going`/`checkedIn` = số buổi nhận tham dự / có mặt; "Có thể" và
  "Không tham dự" không tạo cạnh). Không lưu tên nhóm, tiêu đề, mô tả hay địa điểm.
- **Đồng bộ (`SocialProjector` → `SocialGraphWriter`):** `groups.GroupMembershipChanged`, `groups.GroupDeleted`, `events.CalendarEventChanged` chỉ mang khoá.
  Writer giữ khoá `(:GraphLock {id: 'social:' + tenant})` rồi mới đọc trạng thái hiện hành từ Postgres (`GroupMembershipQuery.rolesIn`, `EventGraphQuery.state`)
  và thay cả tập cạnh của nhóm/sự kiện. Đọc sau khi giữ khoá nên lần ghi sau luôn thấy dữ liệu mới nhất; event lặp hoặc đến muộn vô hại.
  Nhóm đã xoá / sự kiện không còn → `DETACH DELETE` node; sự kiện huỷ giữ node với `status = 'CANCELLED'`.
- **Đối soát (`SocialReconciler`, gọi trong `GraphReconciliationService.reconcile`):** so khoá `Group:id`, `Event:id>status`, `MEMBER_OF:emp>group>role`,
  `ATTENDS:emp>event>going>checkedIn`; nhóm/sự kiện lệch được đồng bộ lại bằng writer. Cũng là cách nạp dữ liệu có từ trước khi có projector.
- **"Người quen"** của một nhân viên: cùng đơn vị đang hiệu lực (`ASSIGNED_TO` nửa mở, chưa huỷ), cùng một nhóm (`MEMBER_OF`), từng cùng nhận tham dự
  sự kiện chưa huỷ (`ATTENDS`). Trọng số = số nguồn nối với mình (1–3), tối đa 2.000 người.
- **REST** (`/api/graph/tenants/{t}/me`, chỉ cho chính người đăng nhập, `limit` 1..20):

| Method | Path | Quyền | Kết quả |
|---|---|---|---|
| GET | `/group-suggestions?limit=5` | `GROUP_READ` | `{groupId, name, description, type, memberCount, knownCount, knownNames[≤3], reasons[UNIT/GROUP/EVENT/POPULAR]}`. Chỉ nhóm **công khai** còn hoạt động, chưa ở, chưa xin vào; điểm = tổng trọng số người quen trong nhóm; thiếu thì bù nhóm công khai đông thành viên (`POPULAR`). |
| GET | `/event-suggestions?limit=5` | `EVENT_READ` | Buổi gần nhất chưa trả lời của các sự kiện trong 30 ngày tới mà mình **xem được** (`events.EventCalendarQuery`, cùng quy tắc trang lịch); xếp theo người quen đã nhận tham dự rồi theo giờ; không ai quen thì `reasons = [UPCOMING]`. Đã trả lời buổi gần nhất thì bỏ cả sự kiện. |
| GET | `/co-attendees?limit=8` | `EVENT_READ` | `{employeeId, fullName, sharedEvents}`: người hay cùng nhận tham dự (sự kiện chưa huỷ), chỉ nhân viên ACTIVE. |

- Neo4j lỗi: gợi ý nhóm chỉ còn `POPULAR`, gợi ý sự kiện chỉ xếp theo giờ, người cùng tham dự rỗng (có log cảnh báo), không trả 503 vì đây là tiện ích phụ.
- Test: `SocialGraphIntegrationTest` (projector, nhóm riêng tư không bị gợi ý, bù POPULAR, xếp sự kiện theo người quen, người cùng tham dự, huỷ sự kiện, đối soát sửa lệch).

### 2i. Phát hiện chấm hộ / dùng chung thiết bị (issue #55)

- **Mô hình (issue #77 chiếu dạng gộp):** cạnh gộp `(:Employee)-[:PUNCHED_AT {day, count, firstAt, lastAt}]->(:Device)` — một cạnh cho mỗi nhân viên × thiết bị × ngày (giờ Việt Nam), **không có node cho từng lượt chấm**; được TÍNH LẠI từ cạnh từng lượt của đúng ngày đó nên replay/event đến muộn không làm lệch số đếm. Cạnh từng lượt `(:Employee)-[:PUNCHED {punchId, ts, day, method}]->(:Device)`, `(:Device)-[:SEEN_ON {punchId, ts}]->(:WifiBSSID)`, `(:Employee)-[:PUNCHED_AT {punchId, ts}]->(:Kiosk)`; `ts` là epoch millis. Dẫn xuất: `(:Employee)-[:CO_PUNCH {count, firstTs, lastTs}]->(:Employee)` (hai người chấm cùng thiết bị cách nhau < 60 giây), **dựng lại trọn bộ** mỗi lần phân tích nên không lệch số đếm.
- **Riêng tư (quyết định cho #77):** dùng event nội bộ mới `PunchDeviceObserved` thay vì mở rộng `AttendancePunchAccepted`; event này chỉ module `graph` nghe, không qua webhook và không mang GPS, nên lượng dữ liệu nhạy cảm gửi ra webhook không đổi.
- **Đồng bộ:** `FraudProjector` nghe `PunchDeviceObserved` → `FraudGraphWriter.record` (MERGE theo `punchId`, idempotent). Nguồn định danh: `deviceId` do ứng dụng gửi (GPS/web/Wifi/QR) → node `Device`; BSSID Wifi → `SEEN_ON`; kiosk QR và **máy chấm công ZKTeco** (id máy trong hệ thống) → node `Kiosk` qua `(:Employee)-[:PUNCHED_AT {punchId, ts}]->(:Kiosk)`. Máy dùng chung (kiosk, ZKTeco) cố ý KHÔNG thành `Device` để không bị báo "dùng chung". Log không có cả thiết bị lẫn kiosk không vào đồ thị.
- **Đối soát** (`FraudReconciler`, chạy trong `GraphReconciliationService`): so mã lượt chấm trong cửa sổ lưu giữ giữa Postgres (đã loại log bị hủy, qua `attendance.AttendanceDeviceQuery`) và Neo4j; bổ sung lượt thiếu, gỡ lượt thừa/bị hủy, rồi dựng lại cạnh gộp (cũng vá cạnh cũ chưa có thuộc tính `day`). Cạnh từng lượt dọn sau `retention-days` (35), cạnh gộp giữ `aggregate-retention-days` (400).
- **Tra cứu:** `GET /api/graph/tenants/{t}/devices/shared?date&minEmployees=2` (`GRAPH_DEVICE_QUERY`, ADMIN/HR, COMPANY) trả thiết bị có từ N nhân viên trở lên chấm trong ngày, từ cạnh gộp (tối đa 200 dòng).
- **Job** `FraudDetectionService.nightly` 03:00 (`crewlink.graph.fraud.cron`), tuần tự từng công ty, cửa sổ `crewlink.graph.fraud.window-days` (7), ngưỡng cặp `crewlink.graph.fraud.min-pair-count` (3), giữ cạnh `crewlink.graph.fraud.retention-days` (35, ít nhất bằng cửa sổ). Ba tín hiệu → nghi vấn Postgres qua `attendance.FraudSuspectSink`: `SHARED_DEVICE` (thiết bị > 1 nhân viên; điểm = số người × số lần chấm), `CO_PUNCH_PAIR` (≥ ngưỡng lần; điểm = 2 × số lần), `CO_PUNCH_CLUSTER` (thành phần liên thông ≥ 3 người của đồ thị cặp đạt ngưỡng; điểm = kích thước cụm × tổng tần suất). Mỗi nghi vấn có `evidence`: thiết bị, `tsA/tsB`, độ lệch giây, số lần (tối đa 5 mẫu/cặp).
- **Thuật toán:** `FraudAnalyzer` (thuần, có `FraudAnalyzerTest`) làm gom cặp + Weakly Connected Components bằng union-find trong ứng dụng. **Chưa dùng GDS/Louvain** vì image `neo4j:5-community` không có GDS; cụm liên thông đã đủ để giao HR, Louvain chỉ cần khi muốn tách cụm lớn thành nhóm con.
- **Endpoint:** `POST /api/graph/tenants/{t}/fraud/detect` (`GRAPH_FRAUD_DETECT`, ADMIN/HR, COMPANY) chạy tay, trả `{sharedDevices, pairs, clusters, coPunchEdges, newSuspects}`. Kết quả xem ở `/api/attendance/tenants/{t}/fraud-suspects`.
- **Index/constraint:** `Device`, `WifiBSSID`, `Kiosk` có unique `(tenantId, id)` (`GraphConstraints`); index quan hệ `PUNCHED(ts)`.
- **Test:** `FraudAnalyzerTest` (không cần Docker), `DeviceGraphIntegrationTest` (cạnh gộp, replay idempotent, event đến muộn, thiết bị dùng chung, kiosk, đối soát + log bị hủy, quyền) và `FraudGraphIntegrationTest` (10 cặp chấm hộ + 1 cụm 3 người + nhân viên bình thường cài sẵn, yêu cầu bắt ≥ 9/10 cặp; quyền 401/403/400/404/409).
- **Chưa kiểm chứng:** mốc "≤ 5 phút cho 5.000 NV × 30 ngày" chưa đo (cần dữ liệu lớn trên Neo4j thật). Truy vấn cặp là O(k²) theo số lần chấm trên mỗi thiết bị trong cửa sổ, có cắt theo `ts`/index; nếu một thiết bị có hàng nghìn lần chấm cần chia cửa sổ.

### 3. Cơ Chế Idempotent & Sequence Guard (Bảo Đảm Thứ Tự):
Mỗi câu lệnh Cypher `MERGE` đều sử dụng guard `at`:
```cypher
MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
MERGE (o:OrgUnit {tenantId: $tenantId, id: $orgUnitId})
MERGE (e)-[r:ASSIGNED_TO]->(o)
WITH r WHERE coalesce(r.at, -1) <= $at
SET r.assignmentId = $assignmentId, ..., r.at = $at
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

`GET /api/graph/tenants/{t}/org/positions/{positionId}/candidates?date=&leaveWithinDays=14&limit=10` (`GRAPH_SCOPE_QUERY` và `ROSTER_READ`): gợi ý điều động vào vị trí. Ứng viên là nhân viên ACTIVE, chưa giữ vị trí, đạt mọi kỹ năng tối thiểu đã khai báo ở roster và không có nghỉ phép vắng mặt trong `leaveWithinDays` ngày; xếp theo tổng cấp vượt yêu cầu rồi ngày vào làm. Vị trí chưa khai báo yêu cầu trả `requirementsConfigured=false` và không có ứng viên. Tính từ Postgres (không qua Neo4j). Chưa tính trần làm thêm, khoảng cách đơn vị, nguyện vọng.
