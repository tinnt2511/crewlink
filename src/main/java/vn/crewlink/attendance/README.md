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

### `OvertimeMonthChanged` (đồng bộ OT tháng sang đồ thị)

Sau mỗi lần `DailyAttendanceService.recalculate` lưu/xóa công ngày, service phát một event cho mỗi (nhân viên, tháng) bị ảnh hưởng trong cùng transaction:
`OvertimeMonthChanged(tenantId, employeeId, year, month, otMinutes, occurredAt)`, trong đó `otMinutes` là **tổng tuyệt đối** OT tháng (ngày thường + nghỉ + lễ) đọc lại từ `attendance_daily` (tháng đã chốt bị bỏ qua vì không tính lại). Module `graph` ghi vào `Employee.otHours_YYYY_MM` / `otHoursMonth` để gợi ý thay ca biết ai còn hạn mức. Tính lại cả tenant sinh một event cho mỗi cặp nhân viên-tháng.

### `AttendanceLineageQuery` (truy vết dòng lương)

Public API chỉ đọc cho module graph: với tháng đã chốt, trả `Month(snapshotId, employeeId, days[])`; mỗi ngày có `dailyId`, các nguồn (log chấm công, đơn nghỉ/giải trình đã duyệt, dòng phân ca) và các điều chỉnh của HR (nhập tay, hủy log).
Mỗi `Day` mang `origin`: `RECORDED` (ghi lại lúc engine tính công) hoặc `DERIVED` ("suy ra": dựng lại sau này). Không trả số phút công hay giá trị tính toán.

**Nguồn gốc ngày công (#93).** Bảng `attendance_daily_sources` (migration `V70`) lưu `(daily_id, source_type, source_id, related_id, origin)` — chỉ khóa tham chiếu; `source_type` ∈ PUNCH, LEAVE, EXPLANATION, ROSTER, MANUAL, VOID; `related_id` là log bị MANUAL/VOID tác động.
Chi tiết hiển thị (hướng/nguồn/giờ log, loại đơn) được nối từ bảng gốc lúc đọc nên không nhân đôi dữ liệu. PK `(daily_id, source_type, source_id)` phục vụ đọc theo ngày, chỉ mục `(source_type, source_id)` phục vụ truy vấn ngược; FK `ON DELETE CASCADE` vì engine xóa dòng công ngày khi hết nguồn. Dung lượng ≈ (log + đơn + 1 phân ca) × ngày × nhân viên (~vài chục hàng nhỏ/nhân viên/tháng), không có cột số.
- `DailyAttendanceService.recalculate` ghi tập nguồn cho từng ngày tính được (log đã lọc hủy trong cửa sổ ngày, đơn đã duyệt giao ngày, giải trình đã duyệt, dòng phân ca, nhập tay/hủy) và **thay thế** tập cũ của ngày đó.
- **Đóng băng khi chốt:** `AttendanceClosureService.close` tính lại bắt buộc ngay trước khi ghi `attendance_month_lines`, nên tập nguồn vừa ghi chính là bản đóng băng; về sau engine bỏ qua tháng đã chốt (`skippedClosedDays`) nên liên kết bất biến (có test).
- **Đối chiếu drift:** `AttendanceLineageQuery.rebuild` dựng lại thuần từ dữ liệu hiện có bằng `DailyCalculator.window`, không đọc/ghi liên kết đã lưu. Hai bên khớp khi dữ liệu nguồn và quy tắc không đổi; lệch nghĩa là quy tắc hoặc dữ liệu nguồn đã đổi sau lúc tính.
- **Backfill:** `month` gặp ngày công của tháng đã chốt chưa có liên kết (chốt trước V70) thì dựng lại một lần và lưu với `origin = DERIVED`, phân biệt với `RECORDED`; các lần đọc sau dùng liên kết đã lưu.

## Engine công ngày (TS-01, TS-02, TS-03)

`V40__create_attendance_daily.sql` thêm `break_minutes`/`tolerance_minutes` cho mẫu ca, bảng `attendance_daily` (unique `employee_id, work_date`) và các cột tổng hợp OT/đêm/đi muộn/nghỉ phép vào `attendance_month_lines`.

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

`V41__create_timesheet_reviews.sql` thêm `attendance_timesheet_reviews` (mỗi **đơn vị tổ chức × tháng**, unique) và `attendance_disputes`. Quyền mới `ATTENDANCE_CONFIRM` chỉ là cổng vào; **người được xác nhận quyết định theo cây tổ chức**, không theo role cố định:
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

## Nhập/sửa log tay (AT-08)

Tuân thủ nguyên tắc "log thô bất biến": **không UPDATE/DELETE log gốc**. `V43__create_manual_punch_adjustments.sql` thêm nguồn `MANUAL` cho `attendance_punches` và hai bảng append-only: `attendance_manual_entries` (log nào là nhập tay, lý do, ai nhập, thay thế log nào) và `attendance_punch_voids` (log nào bị hủy, lý do, ai hủy; unique theo log).
- **Nhập tay** (`POST /punches/manual`): log mới nguồn `MANUAL` do HR nhập; bỏ qua kiểm geofence/công trình và giới hạn 7 ngày của cổng ingest, nhưng vẫn kiểm: nhân viên đang hoạt động trong tenant, không ở tương lai (quá 5 phút), không trước ngày vào làm, không lùi quá 366 ngày, **tháng chưa chốt** (khóa advisory cùng cách PunchService). Công trình lấy từ điều động hiệu lực tại ngày đó (có thể trống). Nguồn `MANUAL` không đi qua `AttendanceIngest` nên không thể giả mạo từ adapter/thiết bị.
- **Hủy** (`POST /punches/{id}/void`) tạo bản ghi hủy; log gốc còn nguyên. Mọi truy vấn tính công (công ngày, chốt tháng, danh sách, xuất báo cáo, tính chiều AUTO_TOGGLE của máy chấm công) **loại log đã hủy**. Log bị hủy không thể hủy lại; máy gửi lại log cũ vẫn trùng id nên không "sống lại".
- **Sửa** (`POST /punches/{id}/correct`) = hủy log gốc + tạo log MANUAL thay thế trong một transaction (chiều giữ nguyên nếu không gửi).
- **Bắt buộc lý do** (5–500 ký tự) cho cả ba thao tác, ghi `AuditTrail` (`MANUAL_CREATED`, `VOIDED`; tên trường, không ghi nội dung lý do vào audit) và lý do nằm trong bảng điều chỉnh. Lịch sử: `GET /punch-adjustments?employeeId?&from&to`.
- Sau mỗi thao tác công ngày của nhân viên được **tính lại ngay** (D−1..D+1) và nhân viên nhận thông báo `TIMESHEET_ADJUSTED` (không nêu lý do/giờ). Log mới còn phát `AttendancePunchAccepted` như mọi chấm công (webhook).
- Quyền mới `ATTENDANCE_ADJUST` (ADMIN, HR), phạm vi COMPANY. Không có luồng duyệt hai người: HR tự chịu trách nhiệm, kiểm soát bằng lý do + audit + thông báo cho nhân viên.
- Tương tác với xác nhận công (TS-05): điều chỉnh đổi hash dữ liệu nên xác nhận cấp quản lý/chốt tháng sẽ bị từ chối (409) cho tới khi tổ trưởng xác nhận lại; hệ thống chưa tự trả bảng công về.

| Method | Path (`/api/attendance/tenants/{tenantId}`) | Quyền |
|---|---|---|
| POST | `/punches/manual` `{employeeId, direction, occurredAt, reason}` | `ATTENDANCE_ADJUST` + COMPANY |
| POST | `/punches/{punchId}/correct` `{direction?, occurredAt, reason}` | `ATTENDANCE_ADJUST` + COMPANY |
| POST | `/punches/{punchId}/void` `{reason}` (204) | `ATTENDANCE_ADJUST` + COMPANY |
| GET | `/punch-adjustments?employeeId&from&to` | `ATTENDANCE_ADJUST` + COMPANY |

Test: `ManualPunchIntegrationTest` (quyền, lý do, giờ tương lai, nhập tay giải quyết bất thường, sửa/hủy giữ nguyên log gốc, hủy trùng 409, báo cáo loại log hủy, lịch sử, tháng đã chốt).

## Chấm công Wifi nội bộ và QR động (AT-03)

`V44__create_wifi_and_qr_kiosks.sql`: `attendance_site_wifi` (BSSID chuẩn hóa chữ thường `aa:bb:..`, unique theo tenant nên suy ra được công trình từ BSSID) và `attendance_kiosks`. Cả hai kênh chỉ là **bằng chứng "đang ở công trình"**, việc ghi log vẫn đi qua `PunchService.selfService` (nguồn `WIFI`/`QR`, nhân viên lấy từ JWT, thời điểm lấy từ server, id sự kiện idempotent do client gửi) nên luật điều động, tháng đã chốt và 7 ngày giống GPS.
- **Wifi** (`POST /punches/wifi {eventId, direction, bssid}`): BSSID phải được HR đăng ký cho một công trình và công trình đó phải là nơi nhân viên đang được điều động. **BSSID do ứng dụng khai báo nên có thể bị giả mạo** (trình duyệt web không đọc được BSSID; cần app di động); chỉ coi là bằng chứng yếu, nên kết hợp GPS/camera khi cần chống gian lận. BSSID lạ nhận cùng thông điệp lỗi để không dò được danh sách.
- **QR động**: màn hình kiosk gọi `GET /api/kiosk/qr` (header `X-Kiosk-Key`, không JWT) mỗi vài giây để lấy mã `v1.<kioskId>.<cửa sổ>.<mac>` đổi mỗi **30 giây**; máy chủ nhận cửa sổ hiện tại và liền trước (tối đa ~60 giây). Nhân viên quét bằng app rồi gọi `POST /punches/qr {token, eventId, direction}`. MAC = HMAC-SHA256 với khóa dẫn xuất từ khóa gốc (`crewlink.attendance.qr-key`, mặc định dùng `crewlink.jwt.secret` — **nên đặt khóa riêng**) + id kiosk + `key_version`, nên không lưu bí mật ký. Key kiosk chỉ lưu dạng băm SHA-256 và chỉ hiện một lần khi tạo/xoay; xoay key tăng version làm key cũ và mọi mã đã phát hết hiệu lực. Kiosk bị tắt hoặc thuộc tenant khác bị từ chối như mã sai.
- **Giới hạn đã biết**: QR không gắn với người quét — ai chụp màn hình gửi đồng nghiệp trong ≤60 giây vẫn dùng được (giảm thiểu bằng thời hạn ngắn, ràng buộc công trình điều động, báo cáo bất thường; nên bật kèm GPS/camera ở công trình rủi ro). Chưa có app quét QR/đọc BSSID, chưa có kiosk chấm công cho người không có smartphone (AT-07), chưa có giới hạn tần suất cho `/api/kiosk/qr`.

| Method | Path | Quyền |
|---|---|---|
| GET/POST | `/api/attendance/tenants/{t}/worksites/{siteId}/wifi` `{bssid, ssid?}` · DELETE `/wifi/{id}` | `ATTENDANCE_CONFIGURE` |
| POST | `/api/attendance/tenants/{t}/punches/wifi` · `/punches/qr` | `ATTENDANCE_PUNCH` |
| GET/POST | `/api/attendance/tenants/{t}/kiosks` · PUT `/kiosks/{id}` · POST `/kiosks/{id}/rotate-key` | `ATTENDANCE_CONFIGURE` |
| GET | `/api/kiosk/qr` | không JWT, `X-Kiosk-Key` |

Test: `QrTokenTest` (cửa sổ, hết hạn, giả mạo, xoay version — không cần Docker) và `SiteChannelIntegrationTest`.

## Tín hiệu chấm công bất thường

`GET /api/attendance/tenants/{t}/punches/anomalies?from&to&jumpMinutes=10` (`ATTENDANCE_AUDIT`, ADMIN/HR, phạm vi công ty, tối đa 32 ngày). Chỉ dùng dữ liệu đã có, **không lưu thêm thiết bị hay vị trí**. Hai tín hiệu: `SAME_COORDINATES` (nhiều nhân viên chấm GPS trong 2 phút với tọa độ trùng khít từng chữ số, thường là cùng một máy hoặc vị trí giả) và `SITE_JUMP` (một nhân viên chấm ở hai công trình cách nhau chưa tới `jumpMinutes` phút). Đây là tín hiệu để hỏi lại, không phải kết luận; kết quả không trả tọa độ, log đã hủy bị loại. Chưa phát hiện được chấm hộ bằng máy khác nhau hay chung thiết bị, vì cần định danh thiết bị mà hệ thống cố ý không lưu.

## Chấm hộ / dùng chung thiết bị (issue #55)

`V76__add_punch_device_and_fraud_suspects.sql`: thêm `device_id`, `wifi_bssid`, `kiosk_id` (nullable) vào `attendance_punches` và bảng `attendance_fraud_suspects` (kind `SHARED_DEVICE`/`CO_PUNCH_PAIR`/`CO_PUNCH_CLUSTER`, `subject_key` unique theo `(tenant, kind, subject_key)`, `employee_ids`/`evidence` JSONB, `risk_score`, `status` OPEN/RESOLVED/DISMISSED).
- Request GPS/web/Wifi/QR nhận thêm `deviceId` tùy chọn (`[A-Za-z0-9._:-]{8,100}`; nên là mã cài đặt ứng dụng đã băm, **do client khai báo nên chỉ là bằng chứng yếu**). `ExternalPunch` có thêm `deviceId, wifiBssid, kioskId` (constructor 9 tham số cũ vẫn dùng được, cho máy chấm công/Excel không có thiết bị). Log mới có thiết bị hoặc kiosk phát `PunchDeviceObserved` (chỉ mã, không vị trí; chỉ nội bộ, **không qua webhook** — `AttendancePunchAccepted` giữ nguyên) cho module `graph`. Máy chấm công ZKTeco ghi id máy vào `kiosk_id`. Cổng đọc `AttendanceDeviceQuery` (log có thiết bị/kiosk, đã loại log bị hủy) phục vụ đối soát đồ thị.
- Cổng `FraudSuspectSink` (public) để `graph` đẩy nghi vấn về Postgres; ghi idempotent, làm mới điểm/bằng chứng nhưng **không mở lại** nghi vấn HR đã xử lý.

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/attendance/tenants/{t}/fraud-suspects?status=` (điểm rủi ro cao trước) | `ATTENDANCE_AUDIT` + COMPANY |
| POST | `/api/attendance/tenants/{t}/fraud-suspects/{id}/resolve` `{status: RESOLVED|DISMISSED, note?}` | `ATTENDANCE_AUDIT` + COMPANY |

Phát hiện nằm ở module `graph` (README graph, mục 2i). Log đã hủy được loại khỏi đồ thị ở lần đối soát đêm kế tiếp. Chưa có: giao việc cho tổ trưởng theo cây tổ chức (hiện HR/ADMIN xem và xử lý).

## Phạm vi dữ liệu theo cây tổ chức (issue #85)

Các endpoint đọc theo nhân viên (`GET /punches`, `/schedules`, `/daily`) và danh sách (`GET /anomalies`, `/explanations`, `/month-closures/{y}/{m}/lines`) dùng
`DataScopeService.canAccess/visible` (COMPANY, SELF, ORG_UNIT = cây con người quản lý trong đúng khoảng ngày, kể cả người điều chuyển tạm). Neo4j lỗi → HTTP 503, không cấp quyền rộng.
Cấu hình ca/chốt tháng/nhập log vẫn yêu cầu COMPANY. `TimesheetReviewService` giữ nguyên logic trưởng đơn vị/HR theo cây tổ chức sẵn có (không đặt thêm bộ lọc thứ hai). Chi tiết và số đo hiệu năng: README `iam`. Test: `graph/ManagerScopeIntegrationTest`.
