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

## Engine công ngày (TS-01, TS-02, TS-03)

`V33__create_attendance_daily.sql` thêm `break_minutes`/`tolerance_minutes` cho mẫu ca, bảng `attendance_daily` (unique `employee_id, work_date`) và các cột tổng hợp OT/đêm/đi muộn/nghỉ phép vào `attendance_month_lines`.

**Công ngày là dữ liệu dẫn xuất**: `DailyCalculator` là hàm thuần (không DB, không trạng thái) từ ca + log + đơn đã duyệt + ngày lễ ra kết quả; `DailyAttendanceService` nạp dữ liệu rồi upsert. Không có API sửa trực tiếp — sửa nguyên nhân (log/đơn/lịch) rồi tính lại.

Quy tắc chính (hằng số trong `DailyCalculator`, tăng `VERSION` khi đổi luật):
- **Gán log vào ngày**: mỗi ngày có cửa sổ `[bắt đầu ca − 4h, kết thúc ca + 6h)`; hai ca kề nhau chia ranh giới tại điểm giữa, ngày nghỉ lấy phần còn lại trong ngày dương lịch nhưng không lấn vào cửa sổ ca kề. Ca qua đêm tính về ngày bắt đầu ca. Log nằm ngoài mọi cửa sổ không được tính (cần HR nhập/giải trình).
- **Giờ làm** = giao của `[vào, ra]` với ca, trừ giờ nghỉ đặt ở giữa ca (chỉ trừ phần có mặt). Vào/ra trong ngưỡng `tolerance_minutes` coi như đúng giờ; quá ngưỡng thì tính **toàn bộ** số phút muộn/sớm. Đơn LATE/EARLY đã duyệt hoàn lại số phút tương ứng.
- **Ký hiệu công**: ≥90% giờ ca → `X` (1 công); ≥50% → `X/2` (0,5); thấp hơn → `V` + bất thường `LOW_HOURS`. Nghỉ đã duyệt: `P` (phép năm), `CĐ` (chế độ), `CT` (công tác) tính 1 công nếu là ngày làm việc theo lịch; `KL` không lương; ngày lễ `L` (1 công); ngày nghỉ tuần `OFF`.
- **OT**: chỉ tính phần làm thêm (trước/sau ca, hoặc toàn bộ thời gian có mặt vào ngày nghỉ/lễ) **tối đa bằng số phút trong đơn OVERTIME đã duyệt**; xếp vào nhóm ngày thường/ngày nghỉ/ngày lễ. Làm thêm không đơn từ 30 phút trở lên → bất thường `OT_WITHOUT_REQUEST` (không tính tiền).
- **Làm đêm**: số phút có mặt trong 22:00–06:00 (kể cả trong giờ ca chính), dùng cho phụ cấp đêm.
- **Bất thường** (`anomalies`): `MISSING_IN`, `MISSING_OUT`, `ABSENT_NO_LEAVE`, `OT_WITHOUT_REQUEST`, `LOW_HOURS`. Ca đang diễn ra (chưa quá giờ kết thúc + 2h) có trạng thái `PENDING`, không báo bất thường. Giải trình quên chấm đã duyệt ghi nhận đủ công. Bất thường tự biến mất khi nguyên nhân được xử lý và công tính lại; hệ thống **chưa** có bước giao người xử lý.
- Chỉ lưu dòng khi có ca được xếp, có log hoặc có đơn nghỉ; ngày nghỉ trống không tạo bản ghi.

**Tính lại theo sự kiện (TS-02)**: `AttendancePunchAccepted` → tính lại nhân viên đó ngày D−1..D+1; `LeaveDecided` (module leave) → các ngày của đơn; duyệt giải trình và tạo lịch ca tính lại ngay ngày liên quan. Tháng đã chốt thì bị bỏ qua. Khi chốt tháng, engine tính lại cả tháng (bỏ qua kiểm tra chốt) rồi đóng băng tổng hợp vào `attendance_month_lines` (`late/early/night/ot_*_minutes`, `paid_leave_days`, `absent_days`) — payroll đọc các cột này qua `AttendanceMonthQuery`. Đổi ngày lễ trong catalog **không** tự tính lại; gọi endpoint tính lại.

| Method | Path (`/api/attendance/tenants/{tenantId}`) | Quyền |
|---|---|---|
| GET | `/daily?employeeId&from&to` | `ATTENDANCE_READ` (SELF hoặc COMPANY) |
| GET | `/anomalies?from&to` | `ATTENDANCE_READ` + COMPANY |
| POST | `/daily/recalculate` `{from,to,employeeId?}` (tối đa 62 ngày) | `ATTENDANCE_CONFIGURE` + COMPANY |

`POST /shifts` nhận thêm `breakMinutes` (0–240) và `toleranceMinutes` (0–120), mặc định 0. Public API mới: `AttendanceMonthQuery` (snapshot tháng đã chốt gồm cột mới). Phụ thuộc mới: `leave` (`LeaveQuery`, event `LeaveDecided`) và `catalog` (`HolidayQuery`).

**Giới hạn đã biết**: nghỉ nửa ngày chưa được mô hình hóa (đơn nghỉ tính theo ngày); giờ nghỉ giữa ca đặt cố định ở giữa ca; làm đêm tính theo thời gian có mặt, chưa tách phần OT không được duyệt; chốt tháng vẫn giữ kiểm tra cũ (thiếu log phải có giải trình) trước khi đóng băng.

Test: `DailyCalculatorTest` (thuần, không cần Docker) và `DailyAttendanceIntegrationTest` (sự kiện log bất đồng bộ, OT cần đơn, nghỉ phép/giải trình, chốt tháng đóng băng tổng hợp).

## Xác nhận bảng công: tổ trưởng → quản lý → HR chốt (TS-05)

`V34__create_timesheet_reviews.sql` thêm `attendance_timesheet_reviews` (mỗi **đơn vị tổ chức × tháng**, unique) và `attendance_disputes`. Quyền mới `ATTENDANCE_CONFIRM` chỉ là cổng vào; **người được xác nhận quyết định theo cây tổ chức**, không theo role cố định:
- Cấp 1 (tổ trưởng): `employee_id` của tài khoản là `head_employee_id` của đơn vị tại cuối kỳ.
- Cấp 2 (quản lý): là trưởng của một đơn vị **cấp trên** (đi ngược `parent_id`, tối đa 20 cấp) tại cuối kỳ.
- HR (`ATTENDANCE_CONFIGURE` COMPANY) xác nhận thay ở cả hai cấp **bắt buộc có lý do** (lưu `*_on_behalf_reason`, có audit) — dùng khi đơn vị chưa có trưởng.
- Tách nhiệm vụ: người xác nhận cấp 2 không được trùng người đã xác nhận cấp 1 (so theo user).

Trạng thái: `PENDING_TEAM` → (tổ trưởng) `TEAM_CONFIRMED` → (quản lý) `MANAGER_CONFIRMED`; quản lý/tổ trưởng/HR có thể **trả về** (kèm lý do) để về `PENDING_TEAM`. Chỉ thao tác với tháng đã kết thúc và chưa chốt.
- Tổ trưởng chỉ xác nhận khi đơn vị **không còn ngày công bất thường** và không còn khiếu nại mở.
- Xác nhận cấp 1 mở **thời hạn khiếu nại** `attendance.confirmation.dispute_hours` (mặc định 24h, 0 = không chờ); cấp 2 bị chặn trong thời hạn và khi còn khiếu nại mở.
- Mỗi xác nhận lưu **hash SHA-256** của công ngày các thành viên đơn vị; dữ liệu đổi sau xác nhận (log, đơn, lịch…) làm xác nhận cấp 2 bị từ chối (409) và buộc trả về xác nhận lại. Thành viên đơn vị = người có điều động giao tháng, tính công theo đúng khoảng điều động.
- **Khiếu nại** (`POST /disputes`): nhân viên khiếu nại ngày công của mình khi bảng công chưa được quản lý xác nhận và chưa quá thời hạn; một khiếu nại mở/ngày. Trưởng đơn vị, quản lý cấp trên hoặc HR xử lý `ACCEPTED`/`REJECTED` kèm ghi chú; `ACCEPTED` hủy xác nhận hiện có để làm lại sau khi HR chỉnh nguyên nhân (log/giải trình/lịch). Hệ thống **không tự sửa công**.
- **HR chốt tháng** (`POST /month-closures`): khi `attendance.confirmation.required = true` mọi đơn vị có công ngày phải ở `MANAGER_CONFIRMED` và hash khớp dữ liệu sau lần tính lại cuối, nếu không 409. Mặc định `false` nên tenant chưa dùng luồng này không bị ảnh hưởng.

| Method | Path (`/api/attendance/tenants/{tenantId}`) | Ai |
|---|---|---|
| GET | `/reviews?year&month` | HR/đọc công ty thấy tất cả; trưởng đơn vị/quản lý chỉ thấy đơn vị mình (kèm cờ `canTeamConfirm`, `canManagerConfirm`) |
| GET | `/reviews/{orgUnitId}/{year}/{month}/timesheet` | Trưởng đơn vị, quản lý cấp trên, HR đọc |
| POST | `/reviews/{orgUnitId}/{year}/{month}/team-confirm` `{onBehalfReason?}` | Tổ trưởng; HR thay |
| POST | `/reviews/{orgUnitId}/{year}/{month}/manager-confirm` `{onBehalfReason?}` | Quản lý; HR thay |
| POST | `/reviews/{orgUnitId}/{year}/{month}/return` `{reason}` | Trưởng đơn vị, quản lý, HR |
| POST / GET | `/disputes` ; `/disputes?year&month` | Nhân viên (`ATTENDANCE_PUNCH`); xem: bản thân, đơn vị phụ trách hoặc HR |
| POST | `/disputes/{id}/resolve` `{outcome, note}` | Trưởng đơn vị, quản lý, HR |

Chưa làm: thông báo đẩy/Zalo cho tổ trưởng và nhân viên (ES-04), tự động leo thang khi quá hạn, xác nhận theo cụm nhiều đơn vị, chế độ ca/đơn vị có nhiều cấp quản lý trung gian bắt buộc. Test: `TimesheetReviewIntegrationTest` (phạm vi theo cây tổ chức, bất thường chặn xác nhận, khiếu nại, tách nhiệm vụ, hash đổi dữ liệu, bắt buộc xác nhận khi chốt).
