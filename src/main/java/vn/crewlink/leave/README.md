# Leave — phép năm và đơn từ

Module sở hữu đơn phép và các đơn tăng ca, công tác, đi muộn/về sớm. PostgreSQL là nguồn sự thật; `V29__leave_accounts_requests.sql` tạo bảng `leave_requests`, khóa ngoại tenant/employee và ràng buộc ngày, loại, số phút. Aggregate root `LeaveRequest` extends `BaseEntity`.

## Chính sách quỹ phép

`LeaveSettings` khai báo bốn setting cấp tenant: `leave.annual.days`, `leave.seniority.years_per_bonus`, `leave.carryover.max_days`, `leave.carryover.expiry_month`. Giá trị mặc định đều bằng 0 vì chính sách doanh nghiệp chưa chốt. Số ngày thâm niên tính theo số năm tròn từ ngày vào làm tại 1/1 của năm; phép chuyển không chuyển tiếp nhiều năm. Ngày nghỉ tính từ thứ Hai đến thứ Sáu; lịch lễ và ca đặc thù chưa được khấu trừ. Số dư được tính từ đơn APPROVED và giữ chỗ cho PENDING, khóa advisory transaction theo tenant/employee/năm trước khi gửi để ngăn oversubscribe. Đơn từ khác không trừ phép năm. Phép chuyển hết hạn sau tháng tenant cấu hình nếu khác 0.

Chính sách loại `LEAVE` (module `policy`, issue #87) thắng tham số tenant: `LeaveService` phân giải chính sách cụ thể nhất của nhân viên (cá nhân > vị trí > đơn vị > công ty, nguồn Postgres) tại ngày tham chiếu của năm xem (năm nay = hôm nay, năm trước = 31/12, năm sau = 1/1) và đọc các khóa `annualDays`, `seniorityYearsPerBonus`, `carryoverMaxDays`, `carryoverExpiryMonth` trong `value`. Khóa vắng thì rơi về setting tenant tương ứng; giá trị không phải số nguyên 0–365 → 400. Nhân viên chưa có điều động hiệu lực chỉ dùng setting tenant. Test: `LeavePolicyIntegrationTest`.

## API và workflow

- `POST /api/leave/tenants/{tenantId}/requests`: `LEAVE_REQUEST`, scope SELF, nhận `kind`, `startDate`, `endDate`, `requestedMinutes` với OVERTIME/LATE/EARLY, `reason`. Các loại: ANNUAL, UNPAID, STATUTORY, OVERTIME, BUSINESS_TRIP, LATE, EARLY.
- `GET /api/leave/tenants/{tenantId}/employees/{employeeId}/requests?year=...`: `LEAVE_READ`, scope SELF/COMPANY.
- `GET /api/leave/tenants/{tenantId}/employees/{employeeId}/balance?year=...`: `LEAVE_READ`, scope SELF/COMPANY; trả ngày cơ bản, thâm niên, chuyển, đã duyệt, đang chờ, còn lại.

Đơn mới được nộp qua `ApprovalGateway` với document type `LEAVE_REQUEST`; `@ApplicationModuleListener` nhận `ApprovalFinished` sau commit và cập nhật trạng thái. `AuditTrail` ghi dấu submit/approve/reject, không lưu nội dung lý do trong audit. Không có API tự duyệt. Không đưa dữ liệu payroll hay thiết bị vào module này.

## Kiểm thử

`JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home ./mvnw clean verify` chạy Testcontainers và ModularityTests. Kiểm tra setting tenant, khóa quỹ phép, workflow, lỗi quyền/đầu vào và dữ liệu PostgreSQL trong `LeaveIntegrationTest`.

## Public API cho công ngày

`LeaveQuery.approved(tenantId, employeeId?, from, to)` trả đơn **đã duyệt** giao khoảng ngày (loại, ngày, số phút) cho engine công ngày của `attendance`. `LeaveDecided` được phát sau khi đơn được duyệt/từ chối (cùng transaction với listener `ApprovalFinished`) để công ngày tính lại; event không mang lý do đơn.

## Domain event `LeaveDecided`

`LeaveDecided(tenantId, employeeId, kind, startDate, endDate, outcome, occurredAt)` phát khi đơn được duyệt/từ chối. Module công tính lại các ngày bị ảnh hưởng; module graph chiếu các loại làm vắng mặt (`LeaveKinds.ABSENCE`: ANNUAL, UNPAID, STATUTORY, BUSINESS_TRIP) thành `(:Employee)-[:ON_LEAVE]->(:LeavePeriod)` để tìm người duyệt thay. `occurredAt` là seq cho consumer idempotent.

`LeaveQuery.absenceSnapshot(tenantId)` trả các đơn nghỉ làm vắng mặt cả ngày đã duyệt (`LeaveKinds.ABSENCE`) dạng `LeaveDecided`, cho đối soát đồ thị theo tenant.

## Phạm vi dữ liệu (issue #85)

`GET /employees/{id}/requests` và `/balance` cho phép COMPANY, SELF hoặc nhân viên thuộc cây tổ chức người xem quản lý trong năm được hỏi (`DataScopeService.canAccess`); Neo4j lỗi → 503. Xem README `iam`.
