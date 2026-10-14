# Module Notification

Gửi thông báo cho đúng một `users.id` và giữ chuông web trên Postgres. Mail và push đi qua Firebase. Producer gọi `vn.crewlink.platform.NotificationService`, không import `notification.internal` và không dùng Firebase SDK.

Producer nghiệp vụ:

- **workflow** → `TASK_ASSIGNED` khi giao việc duyệt (submit / advance). Seed
  `V35` + `V38` (`IN_APP,PUSH,MAIL`).
- **leave** → `LEAVE_DECISION` khi đơn phép APPROVED/REJECTED. Seed
  `V36`/`V37`/`V38` (`IN_APP,PUSH,MAIL`), params `outcome`, `kind`,
  `startDate`, `endDate`.

- **attendance** (`AttendanceNotifier`, nghe event công khai của chính module) → `TIMESHEET_MANAGER_TODO`, `TIMESHEET_REVIEW_OPEN` (kèm hạn khiếu nại), `TIMESHEET_READY_TO_CLOSE`, `TIMESHEET_RETURNED`, `TIMESHEET_DISPUTE_TODO`, `TIMESHEET_DISPUTE_RESOLVED`, `TIMESHEET_ADJUSTED`.
- **payroll** (`PayrollNotifier`) → `PAYSLIP_READY` khi kỳ lương bị khóa (không mang số tiền).
  Template seed ở `V45__seed_timesheet_payroll_templates.sql` (vi + en, kênh mặc định `IN_APP,PUSH` — **không MAIL**: nhân viên thiếu email làm MAIL lỗi và chặn cả chuông, bật MAIL khi hồ sơ email đầy đủ). Người nhận suy ra từ cây tổ chức (trưởng đơn vị, trưởng đơn vị cấp trên gần nhất, thành viên đơn vị) bằng `iam.UserDirectory` (employee → user). Khóa idempotent gồm id nghiệp vụ + thời điểm sự kiện + user.

Chưa gắn job hết hạn hợp đồng, điều động, IAM. Chưa có API employee → user.

## Invariant

- Một `notify` = một người nhận. Không expand phòng ban.
- `templateCode` bắt buộc. Không title/body trên command.
- Kênh = ứng viên (caller hoặc `channel_default`) ∩ preference. Không có dòng preference = ba kênh bật. Giao rỗng → message `SKIPPED`, không history.
- Locale lấy từ `user.locale`. Thiếu bản thì template `vi` active. Không có `vi` thì từ chối trước khi insert.
- `data` null hoặc `{ "path": "/tuong-doi" }`.
- MAIL xong = document Firestore `mail/{messageId}` đã tạo. Không chờ `delivery.state`.
- Firebase tắt (`DisabledFirebaseGateway` / message chứa `"Firebase đang tắt"`):
  MAIL ghi `SKIPPED_DISABLED`, **không** `failMail`/`return` — tiếp tục PUSH + IN_APP.
- Lỗi mail thật (Admin SDK / thiếu email): `FAILED`, chờ 2s / 30s / 60s, rồi `DEAD`.
  `scheduled_at` không bị ghi đè. Listener không ném lỗi để Modulith không dùng backoff riêng.
- PUSH lỗi hoặc không token không chặn history. Không token ghi `SKIPPED_NO_TOKEN`.
- IN_APP xong = dòng history. FCM data message sau đó chỉ đánh thức tab đang mở. Lỗi tín hiệu không xóa history.
- Success: insert history (`message_id` không FK, copy `idempotency_key`) rồi xóa message. `FAILED` / `DEAD` / `SKIPPED` ở lại message.

## Public API

Nằm ở `vn.crewlink.platform`:

| Kiểu | Vai trò |
|---|---|
| `NotificationService` | `notify` trả `UUID` message. `markRead`, `markAllRead` |
| `NotificationCommand` | tenant, user, template, params, data, channels, idempotencyKey, scheduledAt |
| `NotificationChannel` | `IN_APP`, `MAIL`, `PUSH` |

Event `NotificationQueued` (`messageId`, `tenantId`, `occurredAt`) nằm ở package gốc để outbox Modulith ghi `event_publication`. Module khác không nghe event này.

## Schema

Migration `V33__create_notification_schema.sql`. Index inbox tối ưu ở `V34__optimize_inbox_indexes.sql`. (Đã đánh lại số +1 khi merge `main` vì `V32` thuộc `platform`.)

| Bảng | Vai trò |
|---|---|
| `notification_preference` | Ba cờ kênh theo user trong một tenant |
| `notification_template` | Bản `vi`/`en`, system khi `tenant_id` null |
| `notification_message` | Hàng đợi `PENDING/SENDING/FAILED/SKIPPED/DEAD` |
| `notification_history` | Chuông sau success, `read_at` |

Copy một lần `notification.email.enabled` và `notification.push.enabled` từ `user_settings` sang preference. Tenant lấy từ `users.employee_id` → `employees.tenant_id`. User không có employee thì bỏ qua. Hai key bị xóa khỏi `user_settings` và `setting_definitions`. `PlatformSettings` chỉ còn theme và locale.

## REST

JWT. `tenantId` bắt buộc trên các GET/PUT/read. Không permission riêng. Sai tenant → danh sách rỗng.

| Method | Path |
|---|---|
| GET | `/api/notifications/me?tenantId=&status=&page=&size=` |
| GET | `/api/notifications/me/unread-count?tenantId=` |
| POST | `/api/notifications/me/{historyId}/read?tenantId=` |
| POST | `/api/notifications/me/read-all?tenantId=` |
| GET | `/api/notifications/me/preferences?tenantId=` |
| PUT | `/api/notifications/me/preferences?tenantId=` |
| POST | `/api/notifications/me/push-tokens` |
| DELETE | `/api/notifications/me/push-tokens?token=` |

Inbox chỉ history có `IN_APP` trong `channels_result`.

`GET /me` trả `{ items, page, size, hasMore }` (không còn mảng trần). Query:

| Param | Default | Ghi chú |
|---|---|---|
| `status` | `ALL` | `ALL` \| `UNREAD` \| `READ` |
| `page` | `0` | 0-based |
| `size` | `10` | clamp 1..50; `hasMore` qua LIMIT size+1 |

Index partial (V34): `idx_nh_inbox_all`, `idx_nh_inbox_unread`, `idx_nh_inbox_read` trên `(tenant_id, recipient_user_id, processed_at DESC)` với predicate IN_APP (+ read_at).
## Firebase

`CREWLINK_FIREBASE_ENABLED=false` (mặc định) dùng `DisabledFirebaseGateway`
(không mở Admin SDK) — MAIL soft-skip `SKIPPED_DISABLED`, chuông IN_APP vẫn ghi.
Bật mail thật: `CREWLINK_FIREBASE_ENABLED=true` và một trong:
- `CREWLINK_FIREBASE_CREDENTIALS_FILE` = path service account JSON (khuyên dùng local), hoặc
- `CREWLINK_FIREBASE_CREDENTIALS_JSON` = nội dung JSON
(+ Extension Trigger Email trên Firebase). Collection: `mail`,
`notification_tx_logs`, `fcm_tokens`. Mail ghép `CREWLINK_WEB_ORIGIN` + `path`.

## Test

`NotificationIntegrationTest` dùng Testcontainers và `@MockitoBean FirebaseGateway`. Không seed template trong Flyway.

```bash
./mvnw -Dtest=NotificationIntegrationTest,SettingKeyTest,ModularityTests test
./mvnw clean verify
```
