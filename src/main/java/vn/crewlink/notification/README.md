# Notification — thông báo trong ứng dụng, email, Zalo ZNS, push (ES-04)

## I. Nghiệp vụ

- **Hộp thư trong ứng dụng luôn được ghi** (`notifications`) và là nguồn sự thật; email/ZNS/push chỉ là bản chuyển tiếp qua `notification_deliveries`.
- **Idempotent**: unique `(user_id, dedupe_key)`; sự kiện bị giao lại không tạo thông báo trùng. Khóa gồm loại sự kiện, định danh nghiệp vụ và thời điểm sự kiện (để "xác nhận lại sau khi trả về" vẫn báo lần mới).
- **Một kênh chỉ có bản giao khi**: đã cấu hình (`available()`), người nhận không tắt kênh đó (`notification_preferences`) và có thông tin liên hệ (email của hồ sơ nhân viên, số điện thoại tài khoản, hoặc thiết bị đã đăng ký). Kênh chưa cấu hình không tạo bản giao nào nên không có lỗi ồn ào.
- **Gửi nền, thử lại có giới hạn**: `@Scheduled` (mặc định 30s, `crewlink.notification.dispatch-interval-ms`) lấy tối đa 50 bản giao đến hạn bằng `FOR UPDATE SKIP LOCKED` (an toàn nhiều instance); lỗi thì thử lại sau 1, 5, 15, 60 phút rồi `FAILED`.
- **Nội dung không chứa số tiền lương hay lý do đơn** vì email/ZNS đi ra ngoài hệ thống; chỉ nêu việc cần làm và đường dẫn trong ứng dụng.

### Sự kiện → người nhận

| Sự kiện (module nguồn) | Người nhận | Loại |
|---|---|---|
| `TimesheetReviewChanged` TEAM_CONFIRMED (attendance) | Trưởng đơn vị cấp trên gần nhất có chỉ định trưởng (đến lượt xác nhận); mọi thành viên đơn vị (kèm hạn khiếu nại) | `TIMESHEET_MANAGER_TODO`, `TIMESHEET_REVIEW_OPEN` |
| `TimesheetReviewChanged` MANAGER_CONFIRMED | Tài khoản có `ATTENDANCE_CLOSE` trong công ty | `TIMESHEET_READY_TO_CLOSE` |
| `TimesheetReviewChanged` RETURNED | Trưởng đơn vị | `TIMESHEET_RETURNED` |
| `TimesheetDisputeChanged` SUBMITTED | Trưởng đơn vị | `TIMESHEET_DISPUTE_TODO` |
| `TimesheetDisputeChanged` ACCEPTED/REJECTED | Nhân viên khiếu nại | `TIMESHEET_DISPUTE_RESOLVED` |
| `LeaveDecided` (leave) | Nhân viên làm đơn | `LEAVE_DECIDED` |
| `PayrollRunLocked` (payroll) | Mọi nhân viên có phiếu lương hợp lệ | `PAYSLIP_READY` |

Người nhận là nhân viên **có tài khoản ACTIVE**; nhân viên chưa có tài khoản bị bỏ qua. Listener là `@ApplicationModuleListener` (sau commit, bất đồng bộ), nên lỗi thông báo không làm hỏng nghiệp vụ nguồn.

## II. Public API

`NotificationPermissions` (`NOTIFICATION_READ`: ADMIN, HR, MANAGER, EMPLOYEE) và `PushGateway` (điểm cắm nhà cung cấp push). Module này **chỉ lắng nghe** event công khai của attendance/leave/payroll; không module nào phụ thuộc ngược lại. `iam.UserDirectory` (public) cung cấp tra cứu tài khoản/liên hệ.

## III. Triển khai

Migration `V35__create_notifications.sql`: `notifications`, `notification_deliveries` (kênh `EMAIL|ZNS|PUSH`), `notification_preferences`, `notification_devices` (token duy nhất; thiết bị đổi tài khoản được gán lại).

### Cấu hình kênh

| Kênh | Bật khi | Ghi chú |
|---|---|---|
| EMAIL | `spring.mail.host` (+ các `spring.mail.*`) và `crewlink.notification.email.from`; `crewlink.notification.app-base-url` để kèm link | Dùng `JavaMailSender` |
| ZNS | `crewlink.notification.zns.access-token` và `crewlink.notification.zns.template-id` (tùy chọn `...zns.endpoint`) | Gửi mẫu đã duyệt với tham số `title`, `content`, số điện thoại chuyển sang dạng `84xxxxxxxxx`, `error != 0` coi là lỗi. **Tên tham số phải khớp mẫu của doanh nghiệp; đối chiếu tài liệu Zalo + token OA thật trước production — chưa kiểm thử với Zalo thật.** |
| PUSH | Có bean `PushGateway` | **Chưa kèm bản FCM/APNs.** Thiết bị đăng ký qua API; khi có adapter, kênh tự bật. |

### REST (`/api/notifications/me`, quyền `NOTIFICATION_READ`, chỉ dữ liệu của chính tài khoản)

| Method | Path | Ghi chú |
|---|---|---|
| GET | `` `?unreadOnly=&limit=` | Mới nhất trước, tối đa 100 |
| GET | `/unread-count` | |
| POST | `/{id}/read` · `/read-all` | 404 nếu thông báo của người khác |
| GET / PUT | `/preferences` | `{email,zns,push}` + `channelAvailable` cho biết kênh nào đã cấu hình |
| POST / DELETE | `/devices` `{platform: ANDROID|IOS|WEB, token}` · `/devices/{token}` | |

## IV. Chưa làm

Thông báo bất thường công cho tổ trưởng (TS-03 "giao người xử lý"), leo thang khi quá hạn, mẫu thông báo theo ngôn ngữ/tenant, tóm tắt (digest), bản FCM/APNs, kiểm tra webhook trạng thái ZNS.

## VI. Kiểm thử

`ZnsChannelTest` (chuẩn hóa số, request/response với máy chủ giả, không cần Docker) và `NotificationIntegrationTest` (idempotent, cách ly người dùng, đọc/đọc hết, tùy chọn kênh, gửi nền tới push giả và ZNS giả, người nhận theo cây tổ chức, nội dung lương không có số tiền).
