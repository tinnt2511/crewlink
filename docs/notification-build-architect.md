# Notification — Architect vòng build module

Nguồn spec: [notification-module-design.md](notification-module-design.md) mục 9.
Vòng này dựng module `vn.crewlink.notification` và SPI trên `platform`.
Không sửa `ContractService`. Không thêm API employee → `users.id`. Không seed `CONTRACT_EXPIRY`.

## Ranh giới

```text
producer (vòng này: chỉ test)
    │  import vn.crewlink.platform.NotificationService
    ▼
platform.NotificationService / NotificationCommand / NotificationChannel
    │  Spring inject impl
    ▼
notification.internal.NotificationServiceImpl
    │  cùng TX: validate, render, insert message, publish NotificationQueued
    ▼
event_publication  ──sau commit──►  notification.internal.NotificationDispatcher
    │
    ├─ FirebaseGateway (Admin SDK hoặc double trong test)
    └─ @Scheduled NotificationRetryJob  (2s / 30s / 60s, không dùng backoff Modulith)
```

- `platform` giữ `allowedDependencies = {}`. Không class notification nào nằm trong `platform.internal`.
- `package-info` của notification: `@ApplicationModule(allowedDependencies = "platform")` và `@RequiredModules({"platform"})`.
- Producer không import `notification.internal` và không import Firebase SDK.
- Event `NotificationQueued` nằm ở package gốc `vn.crewlink.notification` vì outbox (ADR-006). Payload chỉ `messageId`, `tenantId`, `occurredAt`. Vòng này không có module khác nghe event đó.
- Neo4j không tham gia.

## Cây file

```text
vn.crewlink.platform
  NotificationService.java
  NotificationCommand.java
  NotificationChannel.java

vn.crewlink.notification
  package-info.java
  NotificationQueued.java
  README.md
  internal
    NotificationServiceImpl.java
    NotificationDispatcher.java
    NotificationRetryJob.java
    TemplateRenderer.java
    NotificationMessage.java
    NotificationHistory.java
    NotificationPreference.java
    NotificationTemplate.java
    *Repository.java
    FirebaseGateway.java
    AdminSdkFirebaseGateway.java      # CREWLINK_FIREBASE_ENABLED=true
    DisabledFirebaseGateway.java      # flag false: không mở Admin SDK
    NotificationController.java       # /api/notifications/me
    NotificationView.java
    NotificationPreferenceView.java
    PushTokenRequest.java
    NotificationMapper.java           # MapStruct
  db/migration
    V{n}__create_notification_schema.sql   # crew migrate:create notification create_notification_schema
```

Class trong `internal` package-private. `@Entity`, `@RestController`, `@Service` theo convention repo (controller contract là package-private). Constructor injection, không `@RequiredArgsConstructor`. Comment chỉ ghi lý do, tiếng Việt.

Flyway version do `crew migrate:create` tính. Không sửa migration cũ. Version cao nhất hiện tại trong repo là `V31`.

## Hành vi `notify`

Trong `@Transactional` của caller:

1. `data` khác null mà không có `path` bắt đầu bằng `/` (không host, không scheme) → 400 trước khi insert.
2. Đọc `SettingService.get(tenantId, recipientUserId, PlatformSettings.USER_LOCALE)`. Bản active `(tenant hoặc tenant null, templateCode, locale)`. Thiếu locale đó thì bản `vi` active. Không có `vi` active, template inactive, hoặc thiếu param trong `data_schema` → từ chối trước insert.
3. Ứng viên = `command.channels` nếu khác null, ngược lại `channel_default`. Kết quả = ứng viên ∩ cờ preference. Không có dòng preference = ba kênh bật. Preference không thêm kênh. Giao rỗng → insert `SKIPPED`, không publish event, không Firebase, không history.
4. `idempotencyKey` khác null: nếu history đã có key thì trả `history.message_id`; nếu message còn thì trả id message. Không gửi lần hai.
5. Insert message `PENDING`, title/body đã render, `channels` đã lọc, `attempt_count = 0`. `scheduled_at` giữ giờ hẹn. `next_attempt_at` = `scheduled_at` nếu hẹn tương lai, không thì `now()`.
6. Chỉ khi `next_attempt_at` đã đến và status không phải `SKIPPED`: `publishEvent(new NotificationQueued(messageId, tenantId, now))`.

`notify` trả `UUID` message. Không trả kết quả Firebase.

## Claim và dispatcher

`NotificationDispatcher.on(NotificationQueued)` là `@ApplicationModuleListener`.

Claim một dòng:

```sql
UPDATE notification_message
SET status = 'SENDING', updated_at = now()
WHERE id = ? AND status IN ('PENDING', 'FAILED')
  AND (next_attempt_at IS NULL OR next_attempt_at <= now())
```

Số dòng cập nhật = 0 thì thoát. Listener và `@Scheduled` dùng cùng claim nên không gửi song song.

Sau claim:

| Tập kênh | Việc |
|---|---|
| Có MAIL | `FirebaseGateway.createMail(messageId, ...)`. Id document = id message. Thành công = document đã tạo, không đọc `delivery.state`. |
| Có PUSH | Đọc `fcm_tokens`. Không token → `SKIPPED_NO_TOKEN` trong `channels_result`. FCM từ chối → ghi lỗi kênh. Không đổi status message. |
| Không MAIL, hoặc MAIL đã tạo doc | TX ngắn: `INSERT notification_history` (`message_id` không FK, `idempotency_key`, `read_at` null, `channels_result`) rồi `DELETE notification_message`. |
| Sau commit history, tập có IN_APP | `sendInAppSignal(historyId, path)`. Lỗi hoặc không token: history giữ nguyên. `push_enabled = false` không tắt tín hiệu này. |

MAIL lỗi ghi document:

- Không insert history.
- Không ném exception (publication Modulith hoàn tất).
- `attempt_count` tăng 1.
- Lần lỗi 1 → `next_attempt_at = now() + 2s`, status `FAILED`.
- Lần lỗi 2 → `+ 30s`.
- Lần lỗi 3 → `+ 60s`.
- Lần lỗi 4 → status `DEAD`, `next_attempt_at` null.
- `scheduled_at` không bị ghi đè.

`NotificationRetryJob` `@Scheduled` chọn `PENDING` hoặc `FAILED` có `next_attempt_at <= now()` và gọi cùng hàm dispatch. Process chết giữa listener thì `republish-outstanding-events-on-restart` chạy lại; id document `mail` trùng id message nên ghi lại không tạo document thứ hai.

`DisabledFirebaseGateway` khi `CREWLINK_FIREBASE_ENABLED=false`: không khởi tạo Admin SDK. Test không dùng class này để giả lập success. Test gắn `@MockitoBean FirebaseGateway`.

## REST

`NotificationController` tại `notification.internal`, mapping `/api/notifications`. User = `JWT` subject. Bỏ qua user id trong body. `tenantId` query bắt buộc. Sai tenant → danh sách rỗng, không 404. Không `@PreAuthorize` permission riêng. 401 do filter chain sẵn có.

| Method | Path |
|---|---|
| GET | `/me?tenantId=` |
| GET | `/me/unread-count?tenantId=` |
| POST | `/me/{historyId}/read` |
| POST | `/me/read-all?tenantId=` |
| GET | `/me/preferences?tenantId=` |
| PUT | `/me/preferences?tenantId=` |
| POST | `/me/push-tokens` |
| DELETE | `/me/push-tokens?token=` |

Khi tập có IN_APP, `channels_result` trên history ghi kênh đó đã xong lúc insert. Inbox lọc history của user có IN_APP trong `channels_result`, mới nhất trước. `markRead` nhận `history.id`. PUT preference chỉ ba boolean. POST token upsert `fcm_tokens` theo token (`userId`, `userAgent`, `updatedAt`) qua gateway.

## Migration copy preference

Cùng file schema, sau `CREATE TABLE`:

- Join `users.employee_id` → `employees.tenant_id`.
- Chỉ user có ít nhất một dòng `user_settings` với key `notification.email.enabled` hoặc `notification.push.enabled`.
- Key vắng mặt = `true`. `in_app_enabled = true`. `subject_type = 'USER'`.
- Id dòng copy dùng `gen_random_uuid()` (một lần, không qua Hibernate).
- `DELETE` hai key khỏi `user_settings` và `setting_definitions`.

Java cùng vòng: xóa `NOTIFICATION_EMAIL_ENABLED` và `NOTIFICATION_PUSH_ENABLED` khỏi `PlatformSettings`. Sửa `SettingKeyTest` và mục notification trong `platform/setting.md`. Giữ `user.theme` và `user.locale`.

## Ngoài vòng

Mục 11 của spec: `scanExpiry`, query employee → user, seed template nghiệp vụ, trigger điều động / phép / IAM / workflow, sàn preference phòng ban, cột `extras`.
