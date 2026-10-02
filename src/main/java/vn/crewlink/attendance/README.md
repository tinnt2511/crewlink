# Attendance — HR-11 đến HR-14

Module `vn.crewlink.attendance` quản lý ca làm, lịch phân ca, sự kiện chấm
công, giải trình và bảng công đã chốt. `V28__create_shift_schedule_and_punches`
tạo các bảng `attendance_shift_patterns`, `attendance_schedules`,
`attendance_punches`, `attendance_explanations`, `attendance_month_closures`
và `attendance_month_lines`. Mỗi aggregate root kế thừa `BaseEntity`
(UUIDv7, timestamp). PostgreSQL là nguồn sự thật; Neo4j không dùng để tính
công. Từng lịch ngày có unique `(employee_id,work_date)` nên không thể
phân hai ca trong cùng ngày. Lịch cố định nhận một mẫu `FIXED`, lịch xoay
nhận chu kỳ các mẫu `ROTATING`, materialize tối đa 31 ngày/lần. Công trình
của lịch lấy từ `EmployeeQuery.assignmentAt` vào đúng ngày, không tin ID
do client truyền.

GPS punch lấy thời điểm server, nhân viên từ JWT và tọa độ client; kiểm
assignment hiệu lực, công trình ACTIVE và khoảng cách Haversine <= bán kính
geofence. Thiếu cấu hình geofence trả 409; ngoài phạm vi trả 403. GPS trên
thiết bị vẫn có thể bị giả vị trí; đây là kiểm tra hình học, không phải chứng
minh độ tin cậy của GPS. Nguồn FACE/WIFI/QR/DEVICE chỉ được đưa qua public
`AttendanceIngest` **sau khi integration adapter xác thực nguồn**; không có
REST public cho phép client tự chọn source. Mỗi event có ID idempotent duy
nhất theo `(tenant,source,externalEventId)`, chỉ nhận trong 7 ngày quá khứ
và tối đa 5 phút tương lai. Mọi nguồn đều phải khớp công trình điều động.

Giải trình quên chấm tạo `ATTENDANCE_EXPLANATION` qua `ApprovalGateway`;
chưa cấu hình flow thì trả 409, không lưu đơn nửa chừng. Listener
`@ApplicationModuleListener` nhận `ApprovalFinished`, đổi PENDING thành
APPROVED/REJECTED và ghi audit. Bảng công chỉ chốt **tháng đã kết thúc**,
không còn giải trình PENDING; cặp IN/OUT thiếu phải có giải trình APPROVED.
Snapshot `attendance_month_lines` chứa phút làm, số ngày có công và số
ngày giải trình theo từng nhân viên. Ca qua nửa đêm tính vào ngày IN; cặp
quá 24 giờ bị từ chối. Sau chốt, punch/lịch/giải trình cho tháng đó bị
chặn; PostgreSQL advisory transaction lock ngăn race với thao tác chốt.

| Method | Path (`/api/attendance/tenants/{tenantId}`) | Quyền |
|---|---|---|
| GET/POST | `/shifts` | `ATTENDANCE_READ` / `ATTENDANCE_CONFIGURE` + COMPANY |
| GET/POST | `/schedules` | `ATTENDANCE_READ` của nhân viên / `ATTENDANCE_CONFIGURE` + COMPANY |
| GET/POST | `/punches`, `/punches/gps` | `ATTENDANCE_READ` của nhân viên / `ATTENDANCE_PUNCH` |
| GET/POST | `/explanations` | `ATTENDANCE_READ` + COMPANY / `ATTENDANCE_PUNCH` |
| POST | `/month-closures` | `ATTENDANCE_CLOSE` + COMPANY |
| GET | `/month-closures/{year}/{month}/lines` | `ATTENDANCE_READ` + COMPANY |

`AttendancePermissions` đồng bộ qua `./crew upgrade`. API trả 400 payload
sai, 401 thiếu JWT, 403 sai quyền/scope/geofence, 404 thiếu ID và 409
xung đột lịch/tháng đã chốt. `AttendanceIntegrationTest` dùng JWT thật,
PostgreSQL Testcontainers và Awaitility cho event giải trình. Chạy
`JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home ./mvnw clean verify`.

## Domain event và báo cáo tích hợp

`AttendancePunchAccepted` được phát trong cùng transaction khi ghi punch mới; Spring Modulith chuyển tới subscriber sau commit. Bản ghi idempotent không phát lại event, tránh webhook trùng do client retry. `AttendanceReportQuery` là public API đọc các cột phi nhạy cảm để module integration xuất XLSX; kết quả giới hạn 100000 dòng. `AttendanceIngest` là contract cho adapter thiết bị xác thực từ module integration, không phải public unauthenticated HTTP endpoint.
