# Workflow — CO-18, CO-19, CO-20

Module `vn.crewlink.workflow` quản lý cấu hình luồng duyệt theo loại tài
liệu, quyết định tuần tự, ủy quyền duyệt có thời hạn và lịch sử append-only.
PostgreSQL là nguồn dữ liệu gốc. Các module sở hữu tài liệu chỉ được import
`ApprovalGateway` và `ApprovalFinished` ở root package; không import
`workflow.internal`. API này không tự xác minh rằng `document_id` thực sự
tồn tại hay người gửi sở hữu tài liệu: module sở hữu tài liệu phải xác minh
điều đó trước khi gọi `ApprovalGateway.submit` và xử lý event kết quả.

## CO-18: Cấu hình và chạy nhiều cấp

`V21__create_approval_workflows.sql` tạo `approval_flows` theo
`(tenant_id,document_type,version)`, `approval_steps` với thứ tự 1..N và
`approver_user_id`, `approval_requests` tham chiếu phiên bản luồng. Các
aggregate root extend `BaseEntity` nên có UUIDv7 và timestamp. Admin/HR tạo
DRAFT với 1–20 người duyệt cụ thể, không lặp; từng người phải có quyền
`WORKFLOW_APPROVE` còn hiệu lực trong tenant. Bản nháp được kích hoạt từ
ngày hiện tại hoặc tương lai. Khi kích hoạt phiên bản mới, bản đang mở được
đóng ở ngày bắt đầu phiên bản mới (`saveAndFlush` trước insert/update mới).
Exclusion constraint chặn hai phiên bản chồng hiệu lực; request đã gửi
giữ `flow_id` cũ nên không đổi người duyệt giữa chừng. Phiên bản ACTIVE có
thể bắt đầu ở tương lai; truy vấn `effectiveFrom <= hôm nay < effectiveTo`
mới quyết định luồng được dùng. Không có sửa/xóa steps sau khi tạo; thay đổi
luồng bằng phiên bản mới.

Yêu cầu duyệt đi qua từng cấp theo thứ tự. Chỉ người được gán ở cấp hiện tại
(hoặc người được ủy quyền hợp lệ) được quyết định. Từ chối kết thúc ngay;
duyệt cấp cuối kết thúc APPROVED. Người gửi không được tự duyệt. DB khóa
request khi quyết định và unique `(request_id,step_order)` để tránh hai
quyết định ở cùng cấp. Một tài liệu chỉ có một request PENDING mỗi tenant,
loại và ID.

## Luồng duyệt theo cây tổ chức (#86)

Ngoài luồng cố định (`approverSource=FIXED`, mặc định), luồng có thể là `ORG_TREE`: `orgLevels` (1..10) cấp người duyệt lấy từ
chuỗi trưởng đơn vị của người nộp đơn (loại chứng từ là `documentType` của luồng: `LEAVE_REQUEST`, giải trình công, OT, đổi ca...).
`V70__approval_org_tree_flows.sql` thêm cột cấu hình vào `approval_flows`, bảng `approval_request_steps` (người duyệt từng cấp, chốt lúc
nộp đơn) và `approval_escalations` (nhật ký leo thang, append-only).

- **Nguồn dữ liệu.** workflow không import graph: nó gọi SPI công khai `ApproverResolver` (root package), module `graph` cài đặt
  (`WorkflowApproverResolver` → `ApproverChainService`). Hướng này bắt buộc vì `graph` đã phụ thuộc workflow (`DelegationChanged`), gọi
  ngược lại bằng import trực tiếp sẽ thành vòng phụ thuộc.
- **Chốt người duyệt.** Khi nộp đơn, chuỗi theo nhân viên được đổi sang tài khoản từng cấp. `approver_user_id` là trưởng đơn vị,
  `assignee_user_id` là người thực sự nhận việc; trưởng nghỉ thì người được ủy quyền nhận việc, `delegation_id` ghi rõ ủy quyền.
  Ủy quyền phải còn hiệu lực trong Postgres, nếu không quay về trưởng. Cấp không có tài khoản ACTIVE/quyền `WORKFLOW_APPROVE` bị bỏ qua.
  Quyết định vẫn ghi `approver_user_id` (người được giao), `actor_user_id` (người bấm) và `delegation_id` như CO-19/CO-20.
  `GET /requests/{id}/chain` trả người duyệt từng cấp và các lần leo thang.
- **Neo4j lỗi hoặc không xác định được người duyệt.** `onGraphFailure=FALLBACK` (kèm `approverUserIds`): request chạy theo luồng cố định
  (`approver_source=FIXED_FALLBACK`) và người nộp nhận thông báo `APPROVAL_CHAIN_FALLBACK`. `REJECT`: từ chối nộp đơn
  (503 khi Neo4j lỗi, 409 khi không xác định được người duyệt), không tạo request.
- **Leo thang.** `ApprovalEscalationJob` (mặc định 5 phút/lần, `crewlink.workflow.escalation-delay-ms`) chuyển đơn ORG_TREE có cấp hiện tại
  quá `escalateAfterHours` (mặc định 24) lên cấp kế tiếp; cấp bị bỏ qua mất quyền quyết định. Người nhận việc mới nhận `TASK_ASSIGNED`,
  người nộp và người bị bỏ qua nhận `APPROVAL_ESCALATED`. Cấp cuối không còn cấp để leo nên chỉ đánh dấu. Luồng `FIXED` không leo thang.

## CO-19: Ủy quyền duyệt

`approval_delegations` lưu người ủy quyền (`principal_user_id`), người nhận,
khoảng ngày `[effective_from,effective_to)`, lý do và `revoked_at`. Chỉ người
đang có `WORKFLOW_DELEGATE` tự tạo/thu hồi ủy quyền của mình; người nhận phải
có `WORKFLOW_APPROVE` hợp lệ trong tenant. Không được tự ủy quyền hay tạo
hiệu lực trong quá khứ. Exclusion constraint chặn nhiều ủy quyền còn hoạt
động chồng ngày cho cùng người ủy quyền. Thu hồi không xóa lịch sử; quyết
định đã được duyệt thay vẫn giữ cả principal, actor và delegation ID.

## CO-20: Lịch sử và event

`approval_decisions` là nhật ký append-only: cấp, người được giao, người
thực sự bấm duyệt, ủy quyền (nếu có), kết quả, ý kiến và `decided_at`.
`ApprovalFinished` là domain event record ở root package, chỉ chứa UUID,
loại tài liệu, outcome và timestamp; được publish trong transaction kết
thúc request để consumer sau này có thể dùng `@ApplicationModuleListener`
qua transactional outbox. Hiện chưa có module tài liệu nghe event, vì vậy
chưa có projector Neo4j hoặc thay đổi trạng thái chứng từ cụ thể.

`workflow.DelegationQuery.snapshot(tenantId)` trả mọi ủy quyền của công ty (kể cả đã thu hồi) dạng `DelegationChanged` cho đối soát đồ thị.

`DelegationChanged(tenantId, delegationId, principalUserId, delegateUserId, effectiveFrom, effectiveTo, revoked, occurredAt)` được publish trong
transaction tạo/thu hồi ủy quyền; module graph chiếu thành cạnh `(:Employee)-[:DELEGATES_TO]->(:Employee)` (xem Graph). Định danh theo user,
không chứa lý do ủy quyền.

| Method | Path (prefix `/api/workflow/tenants/{tenantRef}`) | Quyền | Hành vi |
|---|---|---|---|
| GET/POST | `/flows` | `WORKFLOW_READ` / `WORKFLOW_CONFIGURE` + COMPANY scope | Liệt kê/tạo bản nháp. |
| GET | `/flows/{id}` | `WORKFLOW_READ` + COMPANY scope | Chi tiết cả người duyệt theo thứ tự. |
| PUT | `/flows/{id}/activate` | `WORKFLOW_CONFIGURE` + COMPANY scope | Kích hoạt từ `effectiveFrom`. |
| GET/POST | `/requests` | `WORKFLOW_READ` / `WORKFLOW_SUBMIT` + scope tenant | Liệt kê/gửi tài liệu. |
| GET | `/requests/{id}` | `WORKFLOW_READ` + quyền xem request | Chi tiết trạng thái hiện tại. Phản hồi (cả danh sách) có thêm `currentApproverUserId` và `canDecide` (người đang đăng nhập duyệt được cấp hiện tại, trực tiếp hoặc qua ủy quyền). |
| GET | `/requests/{id}/history` | `WORKFLOW_READ` + quyền xem request | Lịch sử người duyệt, thời điểm, ý kiến. |
| POST | `/requests/{id}/decisions` | `WORKFLOW_APPROVE` + người duyệt hiện tại/ủy quyền | `APPROVED` hoặc `REJECTED`, ý kiến. |
| GET/POST | `/delegations` | `WORKFLOW_DELEGATE` + scope tenant | Ủy quyền của tôi/tạo ủy quyền. |
| DELETE | `/delegations/{id}` | `WORKFLOW_DELEGATE` + chủ ủy quyền | Thu hồi, trả 204. |

`tenantRef` nhận `tenants.code` dễ đọc (ví dụ `CL-CORP`) hoặc UUID để tương thích
client cũ; hệ thống luôn chuẩn hóa về UUID trước khi truy cập dữ liệu.

`WorkflowPermissions` khai báo role mặc định: CONFIGURE ADMIN/HR;
SUBMIT/READ tất cả bốn role; APPROVE/DELEGATE ADMIN/HR/MANAGER. Từng
service kiểm tra thêm scope/người dùng cụ thể; JWT thiếu trả 401, quyền
hoặc đối tượng ngoài scope trả 403, không có ID trả 404, dữ liệu sai trả
400, trạng thái không hợp lệ/trùng thời gian trả 409. Chạy `./crew upgrade`
sau deploy để đồng bộ quyền.

`WorkflowIntegrationTest` dùng TestRestTemplate với JWT thật và PostgreSQL
Testcontainers, xác nhận hai cấp tuần tự, khóa sai người duyệt, ủy quyền,
audit, khoảng hiệu lực, lỗi 400/401/403/404/409. Module chưa có projection
Neo4j; `./mvnw clean verify` vẫn chạy các test projector hiện có và
`ModularityTests`.
