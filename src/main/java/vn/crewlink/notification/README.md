# Module Notification

Gửi thông báo cho đúng một `users.id` và giữ chuông web trên Postgres. Mail và push đi qua Firebase. Producer gọi `vn.crewlink.platform.NotificationService`, không import `notification.internal` và không dùng Firebase SDK.

Producer nghiệp vụ (cùng TX, chỉ `platform.NotificationService`):

- **workflow** → `TASK_ASSIGNED` khi giao việc duyệt (submit / advance), gồm
  cả delegate active. Seed `V47` + `V50`. `DELEGATION_GRANTED` khi tạo ủy
  quyền (`V53`).
- **leave** → `LEAVE_DECISION` khi đơn phép APPROVED/REJECTED. Seed
  `V48`/`V49`/`V50`, params `outcome`, `kind`, `startDate`, `endDate`.
- **attendance** → `EXPLANATION_DECISION` khi duyệt giải trình; timesheet
  `TIMESHEET_AWAITING_MANAGER` / `TIMESHEET_RETURNED`; dispute
  `DISPUTE_SUBMITTED` / `DISPUTE_RESOLVED`. Seed `V53`. Map
  employee→user qua `UserDirectory`; không có user thì bỏ qua notify.
- **contract** → `SIGNATURE_REQUESTED` / `CONTRACT_SIGNED` (`V53`,
  `path=/contracts`).

Chưa gắn job hết hạn hợp đồng (`CONTRACT_EXPIRY`), điều động, IAM.
- **chat** → `CHAT_MESSAGE` khi có tin nhắn 1-1 mới (listener `ChatMessageSent`
  sau commit). Seed `V55` chỉ kênh `PUSH` — chat có danh sách hội thoại và số
  chưa đọc riêng nên không ghi chuông IN_APP. Params `senderName`, `preview`;
  data `{ "path": "/chat/{conversationId}" }`; idempotency `chat:message:{id}`.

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
- Không có email người nhận: MAIL `SKIPPED_NO_EMAIL`, vẫn ghi IN_APP (giống PUSH không token).
- Lỗi mail thật (Admin SDK): `FAILED`, chờ 2s / 30s / 60s, rồi `DEAD`.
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

Migration `V45__create_notification_schema.sql`. Index inbox tối ưu ở `V46__optimize_inbox_indexes.sql`.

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
| GET | `/api/notifications/push-config` — cấu hình Firebase cho trình duyệt `{enabled, web}`; `enabled=false` khi Firebase tắt hoặc thiếu `CREWLINK_FIREBASE_WEB_*` |
| POST | `/api/notifications/me/push-tokens` |
| DELETE | `/api/notifications/me/push-tokens?token=` |

Inbox chỉ history có `IN_APP` trong `channels_result`.

`GET /me` trả `{ items, page, size, hasMore }` (không còn mảng trần). Query:

| Param | Default | Ghi chú |
|---|---|---|
| `status` | `ALL` | `ALL` \| `UNREAD` \| `READ` |
| `page` | `0` | 0-based |
| `size` | `10` | clamp 1..50; `hasMore` qua LIMIT size+1 |

Index partial (V46): `idx_nh_inbox_all`, `idx_nh_inbox_unread`, `idx_nh_inbox_read` trên `(tenant_id, recipient_user_id, processed_at DESC)` với predicate IN_APP (+ read_at).
## Firebase

`CREWLINK_FIREBASE_ENABLED=false` (mặc định) dùng `DisabledFirebaseGateway`
(không mở Admin SDK) — MAIL soft-skip `SKIPPED_DISABLED`, chuông IN_APP vẫn ghi.
Bật mail thật: `CREWLINK_FIREBASE_ENABLED=true` và một trong:
- `CREWLINK_FIREBASE_CREDENTIALS_FILE` = path service account JSON (khuyên dùng local), hoặc
- `CREWLINK_FIREBASE_CREDENTIALS_JSON` = nội dung JSON
(+ Extension Trigger Email trên Firebase). Collection: `mail`,
`notification_tx_logs`, `fcm_tokens`. Mail ghép `CREWLINK_WEB_ORIGIN` + `path`.

Web push: điền `CREWLINK_FIREBASE_WEB_*` (Project settings > General > Web app; VAPID key ở Cloud Messaging >
Web Push certificates). Web gọi `GET /push-config`, đăng ký service worker, lấy FCM token rồi `POST /me/push-tokens`.

FCM gọi qua `NetHttpTransport` (java.net), không qua transport Apache mặc định của firebase-admin: Spring Boot
ép `httpclient5` lên 5.4+, bản này tự giải nén gzip nên SDK giải nén lần hai và ném "Not in GZIP format" — tin
vẫn tới thiết bị nhưng mọi push bị ghi `FAILED` và mất mã lỗi token chết. `AdminSdkFirebaseGatewayTest` giữ cấu hình này.

## Test

`NotificationIntegrationTest` dùng Testcontainers và `@MockitoBean FirebaseGateway`. Không seed template trong Flyway.

```bash
./mvnw -Dtest=NotificationIntegrationTest,SettingKeyTest,ModularityTests test
./mvnw clean verify
```
