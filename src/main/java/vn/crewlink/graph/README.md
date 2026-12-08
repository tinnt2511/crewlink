# Module: Graph (`vn.crewlink.graph`)

## I. Giới thiệu & bối cảnh nghiệp vụ
Module **Graph** chứa các truy vấn **quan hệ nhiều tầng** của hệ thống: cây tổ chức theo thời gian, chuỗi người duyệt, phạm vi dữ liệu của quản lý, gợi ý thay ca, phát hiện chấm hộ,
truy vết dòng lương, đồ thị công thức lương, gợi ý nhóm/sự kiện.

- **Nguồn dữ liệu duy nhất là PostgreSQL.** Mọi truy vấn là SQL (CTE đệ quy khi cần đi qua cây) đọc thẳng các bảng gốc, nên **không có read model riêng, không có đồng bộ, không có độ trễ**
  (đổi cây tổ chức/điều động có hiệu lực ngay) và không có thêm hạ tầng để vận hành.
- Trước đây module dùng Neo4j làm read model đồng bộ qua domain event; đã thay bằng Postgres (xem "Ghi chú chuyển đổi" cuối file).
- Module không ghi dữ liệu nghiệp vụ: chỉ đọc, ngoại trừ job phát hiện chấm hộ đẩy nghi vấn về `attendance` qua `FraudSuspectSink`.

## II. Public API & giao tiếp module
- `vn.crewlink.graph.ScopeQuery.employeesManagedBy(tenantId, managerEmployeeId, from, to)` → `Set<UUID>`: mã nhân viên trong phạm vi quản lý (xem 2c). Module khác không import `graph` mà dùng cổng
  `iam.ManagedEmployees` (cài đặt bởi `graph.internal.GraphManagedEmployees`).
- `vn.crewlink.graph.GraphPermissions`: khai báo quyền. Endpoint truy vấn nằm ở `graph.internal`.
- Cầu nối nội bộ: `workflow.ApproverResolver` (chuỗi người duyệt, `WorkflowApproverResolver`), `roster.SwapCycleValidation` (`GraphSwapCycleValidation`).
- Đọc dữ liệu module khác qua **API đọc công khai** khi có (`PolicyQuery`, `RosterQuery`, `LeaveQuery`, `EmployeeQuery`, `OrganizationQuery`, `PayrollLineageQuery`, `AttendanceLineageQuery`,
  `PayrollGraphSnapshot`, `GroupMembershipQuery`, `EventCalendarQuery`); các truy vấn cần JOIN/đệ quy trên bảng tổ chức, điều động, roster, nghỉ phép, ủy quyền, log chấm công, nhóm và RSVP
  dùng `JdbcClient` **chỉ đọc** trong `graph.internal` (`OrgTreeData`, `RosterGraphData` và các service). Đây là ngoại lệ có chủ đích với quy tắc "không đọc bảng module khác", vì cây tổ chức theo ngày
  không biểu diễn hiệu quả qua API từng bản ghi; khi đổi schema các bảng này phải rà lại module graph.

## III. Chi tiết triển khai (`*.internal`)

### 2a. Cây tổ chức theo hiệu lực
- `org_unit_versions` có `parent_id` và `head_employee_id` theo từng phiên bản (`effective_from`, `effective_to`, nửa mở `[from, to)`); `employee_assignments` là điều động (chỉ `status = 'ACTIVE'`, điều động đã hủy bị bỏ qua).
- Truy vấn theo ngày chỉ đi qua phiên bản có hiệu lực tại ngày đó (đi lên: `parent_id` của phiên bản hiệu lực; đi xuống: các phiên bản con có `parent_id` = đơn vị đó).
- Chỉ mục: `idx_org_unit_versions_parent`, `idx_org_unit_versions_head` (V83), `idx_employee_assignments_org_unit`.

### 2b. Truy vấn (`/api/graph`, quyền `GRAPH_ROSTER_QUERY`, phạm vi công ty)
| Method | Path | Mô tả |
|---|---|---|
| GET | `/tenants/{t}/roster/slots/{slotId}/replacements?absentEmployeeId&limit=5` | Top người thay: đủ `minLevel` mọi kỹ năng dây chuyền, không trùng ca và nghỉ ≥ `roster.min_rest_hours` so với mọi ca khác, `OT tháng + giờ ca ≤ roster.ot.monthly_cap_hours`, đang ACTIVE. Xếp theo OT tăng dần rồi tổng cấp kỹ năng giảm dần. OT tháng tính từ `attendance_daily`. |
| GET | `/tenants/{t}/roster/swap-cycles?from&to&employeeId&maxLength=4&limit=20` | Chuỗi đổi ca vòng 2–4 người: mỗi người nhận ô ca của người kế tiếp và trả ô ca mình; mọi thành viên phải thỏa kỹ năng, trùng ca/nghỉ giữa ca (không tính ca mình trả), trần OT (chỉ tính phần giờ tăng thêm). |
| GET | `/tenants/{t}/roster/skill-risks` | Kỹ năng "điểm đơn lẻ": `holders`, `lines`, `minQualifiedHolders`, `betweenness`, `singlePoint` (≤ 1 người đủ cấp). |
| GET | `/tenants/{t}/roster/cross-training` | Gợi ý đào tạo chéo: người đã đủ mọi kỹ năng còn lại của một dây chuyền và chỉ thiếu đúng một cấp ở một kỹ năng; kỹ năng `singlePoint` xếp trước. Chỉ người ACTIVE. |
| GET | `/tenants/{t}/roster/shortages?from&to` | Dự báo thiếu người theo ca (tối đa 63 ngày), dùng `RosterQuery` và `LeaveQuery`. |

- Vòng đổi ca: nạp các nguyện vọng đổi ca còn hiệu lực trong khoảng ngày (`RosterGraphData.wantEdges`: người muốn → ô ca → người đang giữ) rồi liệt kê vòng k người bằng DFS trong bộ nhớ (người đầu có `id` nhỏ nhất để
  mỗi vòng một lần, tối đa 500 vòng mỗi độ dài); ràng buộc từng người kiểm trong Java (`ShiftReplacementService.feasible`).
- `betweenness` tính bằng thuật toán Brandes trong ứng dụng trên đồ thị Employee–Skill–Line của tenant.
- OT: tổng `ot_weekday + ot_rest + ot_holiday` của tháng chứa ô ca; tháng chưa có dữ liệu coi là 0 giờ. Người thay được xem như làm **thêm** toàn bộ giờ ô ca.

### 2c. Phạm vi dữ liệu theo cây tổ chức (`ScopeService`, issue #54, #85)
- **Thuật toán (một CTE đệ quy):** các đơn vị người này làm trưởng trong khoảng ngày → mọi đơn vị cháu (tối đa 12 cấp) → nhân viên có điều động trùng khoảng ngày. Một nhân viên chỉ thuộc phạm vi khi bốn khoảng —
  ngày cần xem, thời gian làm trưởng, **mọi phiên bản cha trên đường từ đơn vị quản lý xuống đơn vị của họ** và thời gian điều động — cùng giao nhau (nửa mở `[from, to)`). Người điều chuyển tạm chỉ xuất hiện ở đơn vị nhận trong
  đúng khoảng điều chuyển, người đã chuyển đi biến mất sau ngày chuyển. `from`/`to` bao gồm hai đầu, tối đa 367 ngày.
- Không còn cache Redis phạm vi (truy vấn trực tiếp nên luôn mới); không còn trạng thái "đồ thị không khả dụng" (Postgres lỗi thì cả hệ thống lỗi).
- **REST** (`/api/graph/tenants/{t}/scope`): `GET ?managerEmployeeId&from&to` (`GRAPH_SCOPE_QUERY`, ADMIN/HR) và `GET /me?from&to` (`GRAPH_SCOPE_SELF`, nhân viên gắn với tài khoản).
- **Đã nối vào chấm công, nghỉ phép, lương (#85)** qua cổng `iam.ManagedEmployees` (xem README module `iam`). Test: `ScopeIntegrationTest`, `ManagerScopeIntegrationTest`, `OrgTreeHistoryIntegrationTest`.

### 2d. Chuỗi người duyệt động (`ApproverChainService`, issue #53)
`GET /api/graph/tenants/{t}/approvers?employeeId&date=&levels=3` (quyền `GRAPH_APPROVER_QUERY`; `date` mặc định hôm nay, `levels` 1..10). Trả `ApproverChain{orgUnitId, approvers[{level, orgUnitName, approverEmployeeId, code, fullName, managerEmployeeId, delegated, delegationId}]}`.
- Đơn vị của người đề nghị = điều động hiệu lực tại ngày (điều chuyển tạm → đơn vị nhận). Đi lên theo phiên bản cha hiệu lực tại ngày (tối đa 12 cấp), lấy trưởng của phiên bản hiệu lực. Đơn vị không có trưởng → leo lên cấp cha kế tiếp.
- Người đề nghị là trưởng thì không tự duyệt (bỏ qua cấp đó). Mỗi người xuất hiện một lần. Nhân viên không ACTIVE bị loại.
- Trưởng có ủy quyền đang hiệu lực (`approval_delegations`, chưa thu hồi, `[from, to)`, quy từ tài khoản về nhân viên qua `users.employee_id`) → người được ủy quyền duyệt thay (phải ACTIVE, không nghỉ, không phải người đề nghị);
  trưởng đang nghỉ (`leave_requests` đã duyệt, loại vắng cả ngày `LeaveKinds.ABSENCE`, `[from, to]` đóng) mà không có người thay dùng được → bị bỏ qua; ủy quyền không dùng được và trưởng không nghỉ → trưởng.
- Hiệu năng (`ApproverChainIntegrationTest`): chuỗi 5 cấp trên cây 781 đơn vị / 5.000 nhân viên, p95 ≤ 50 ms (đo cả HTTP + JWT).

### 2e. Chính sách theo cấp (`PolicyResolutionService`, issue #57, #78)
- `GET /api/graph/tenants/{t}/policies/resolve?employeeId&type&date=` (`GRAPH_POLICY_QUERY`): chính sách cụ thể nhất kèm nguồn gốc (cá nhân > vị trí > đơn vị gần nhất đi lên cây > công ty) — gọi `policy.PolicyQuery.resolve`, 404 nếu không có chính sách nào.
- `GET .../policies/coverage?type&date=`: phủ chính sách — số nhân viên ACTIVE theo cấp của chính sách thắng (`byLevel`), `uncovered` và tối đa 200 mã trong `uncoveredEmployeeIds`; phân giải hàng loạt qua `PolicyQuery.resolveAll`.

### 2f. Kế nhiệm, mô phỏng tái cấu trúc, gợi ý điều động
- `GET .../org/succession?date=&leaveWithinDays=30` (`GRAPH_SCOPE_QUERY`): đơn vị không có trưởng (`NO_HEAD`), trưởng không ACTIVE (`HEAD_INACTIVE`) hoặc có nghỉ phép đã duyệt trong N ngày tới (`HEAD_ON_LEAVE`), kèm tối đa 5 ứng viên
  (trưởng các đơn vị con trước, rồi thành viên vào làm lâu nhất). Chỉ là gợi ý.
- `GET .../org/units/{unitId}/simulate-move?newParentId=&date=` (chỉ đọc): ai mất/được thêm phạm vi nhìn thấy nhóm khi chuyển đơn vị sang cha mới; 400 khi chuyển vào chính nó hoặc đơn vị con.
- `PositionCandidateService`: gợi ý điều động vào một vị trí theo kỹ năng tối thiểu HR khai báo (`RosterQuery.positionRequirements`).

### 2g. Đồ thị công thức lương (`FormulaGraphService`, issue #56, #88)
`/api/graph/tenants/{t}/payroll` (quyền `GRAPH_PAYROLL_QUERY`, ADMIN/HR):
- `GET /order?date=` — thứ tự tính theo phiên bản **hiệu lực tại ngày**, đúng thuật toán của engine (DFS hậu thứ tự theo `sortOrder, code`) nên khớp `PayrollComponentOrder.evaluationOrder`; kèm `unresolvedReferences`. Có vòng → 409 kèm đường đi.
- `GET /cycles?date=` — các vòng phụ thuộc đang có (tối đa 5). Rỗng nghĩa là DAG.
- `GET /impact?code=&date=` — thành phần phụ thuộc trực tiếp/gián tiếp (kèm `depth`) và số nhân viên bị ảnh hưởng: `scope = POLICY` (biến lấy từ chính sách, chia theo chính sách thắng), `TENANT` (cả công ty), `NONE`.
- Nguồn: `PayrollGraphSnapshot.formulas` (mọi phiên bản công thức). Chặn lưu công thức tạo vòng nằm ở payroll (`ComponentService.validateFormula`). Duyệt đồ thị làm trong Java (O(V+E)); test 300 thành phần dạng kim cương ≤ 1 giây.

### 2h. Truy vết dòng lương (`PayslipLineageService`, issue #59, #92–#94)
- Dựng **theo yêu cầu** từ dữ liệu bất biến của kỳ đã khóa: `payroll.PayrollLineageQuery` (dòng lương, hồ sơ lương/tham số pháp lý đã dùng, cờ `usesAttendance`) và `attendance.AttendanceLineageQuery`
  (bảng công chốt → ngày công → log/đơn/phân ca/điều chỉnh; ghi lại lúc tính công `RECORDED`, hoặc dựng lại `DERIVED` cho tháng chốt trước đó). Không còn bước chiếu/backfill nên kỳ khóa cũ truy vết được ngay.
- Chỉ trả khóa tham chiếu và nhãn (mã, ngày, loại, hướng/nguồn log), không số tiền, giá trị đầu vào hay số phút công.
- **API** (`/api/graph/tenants/{t}`): `GET /payslip-lines/{lineId}/lineage?depth=1..3` (`GRAPH_LINEAGE_QUERY`; tầng 1 công thức + hồ sơ lương/tham số + bảng công, 2 thêm ngày công, 3 thêm log/đơn/phân ca);
  `GET /me/payslip-lines/{lineId}/lineage` (`GRAPH_LINEAGE_SELF`, chỉ dòng của chính mình); `GET /attendance/affected-runs?adjustmentId=` hoặc `?employeeId&date=`: chỉnh sửa/ngày công ảnh hưởng tới kỳ lương nào, kèm mã các dòng lương.
- Dòng lương của kỳ chưa khóa → 404.

### 2i. Nhóm, sự kiện và gợi ý (`SocialService`, GRP-08, EVT-09)
- "Người quen" của một nhân viên: cùng đơn vị đang hiệu lực, cùng một nhóm còn hoạt động, từng cùng nhận tham dự một sự kiện chưa huỷ (RSVP `GOING` hoặc đã điểm danh). Trọng số = số nguồn nối với mình (1–3), tối đa 2.000 người.
- REST (`/api/graph/tenants/{t}/me`, `limit` 1..20): `GET /group-suggestions` (`GROUP_READ`; chỉ nhóm công khai, chưa ở/chưa xin vào; thiếu thì bù nhóm đông thành viên `POPULAR`),
  `GET /event-suggestions` (`EVENT_READ`; buổi chưa trả lời trong 30 ngày tới mình xem được, xếp theo người quen đi rồi theo giờ), `GET /co-attendees` (`EVENT_READ`).

### 2j. Phát hiện chấm hộ / dùng chung thiết bị (issue #55, #77)
- Đọc thẳng `attendance_punches` (cột `device_id`, bỏ log có bản ghi trong `attendance_punch_voids`); chỉ mục `ix_attendance_punches_device` (V84). Không có dữ liệu GPS đi qua module này.
- Job `FraudDetectionService.nightly` 03:00 (`crewlink.graph.fraud.cron`), tuần tự từng công ty; cửa sổ `crewlink.graph.fraud.window-days` (7), ngưỡng cặp `crewlink.graph.fraud.min-pair-count` (3). Ba tín hiệu → nghi vấn Postgres qua
  `attendance.FraudSuspectSink`: `SHARED_DEVICE` (thiết bị > 1 nhân viên; điểm = số người × số lần chấm), `CO_PUNCH_PAIR` (hai người chấm cùng thiết bị cách nhau < 60 giây, từ ngưỡng lần trở lên; điểm = 2 × số lần),
  `CO_PUNCH_CLUSTER` (thành phần liên thông ≥ 3 người của các cặp đạt ngưỡng; điểm = kích thước cụm × tổng tần suất). Mỗi nghi vấn có `evidence`.
- `FraudAnalyzer` (thuần, có unit test) gom cặp và tìm cụm liên thông bằng union-find.
- `POST /api/graph/tenants/{t}/fraud/detect` (`GRAPH_FRAUD_DETECT`) chạy tay; `GET /api/graph/tenants/{t}/devices/shared?date&minEmployees=2` (`GRAPH_DEVICE_QUERY`) tra thiết bị có từ N nhân viên trở lên chấm trong ngày (giờ Việt Nam, tối đa 200 dòng).

## IV. Kiểm thử
Integration test (Testcontainers Postgres + Redis): `ApproverChainIntegrationTest`, `ScopeIntegrationTest`, `ManagerScopeIntegrationTest`, `OrgTreeHistoryIntegrationTest`, `RosterGraphIntegrationTest`, `PolicyGraphIntegrationTest`,
`FormulaGraphIntegrationTest`, `PayslipLineageIntegrationTest`, `SocialGraphIntegrationTest`, `DeviceGraphIntegrationTest`, `FraudGraphIntegrationTest`; test dữ liệu tổ chức dùng `support.OrgFixtures` ghi thẳng bảng gốc.
Unit test: `ScopeServiceTest`, `ShiftReplacementServiceTest`, `RestructureSimulationServiceTest`, `FraudAnalyzerTest`, `ShortageForecastServiceTest`, `PositionCandidateServiceTest`.

## V. Ghi chú chuyển đổi (Neo4j → Postgres)
- Đã gỡ: dependency `neo4j-java-driver`, cấu hình `crewlink.neo4j.*`, service Neo4j trong các file compose, mọi projector/đối soát (`GraphReconciliationService`, `POST /api/graph/reconcile`, `GET /api/graph/sync-latency`,
  `lineage-backfill`), quyền `GRAPH_RECONCILE`, các domain event chỉ phục vụ đồng bộ (`OrgUnitChanged`, `WorkSiteChanged`, `EmployeeAssignmentChanged`, `SkillChanged`, `LineChanged`, `EmployeeSkillsChanged`, `ShiftSlotChanged`,
  `SwapWantChanged`, `OvertimeMonthChanged`, `PunchDeviceObserved`, `PayrollRunLocked`, `PolicyChanged`, `DelegationChanged`, `CalendarEventChanged`) cùng các hàm snapshot đối soát.
- Hợp đồng REST của các endpoint truy vấn giữ nguyên; endpoint/quyền/job đồng bộ ở trên không còn.
- Biến môi trường `NEO4J_*` không còn dùng; dữ liệu trong volume Neo4j cũ có thể xóa.
