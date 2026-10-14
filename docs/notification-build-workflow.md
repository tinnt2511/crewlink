# Notification — Workflow ECC

Architect: [notification-build-architect.md](notification-build-architect.md).
Spec: [notification-module-design.md](notification-module-design.md) mục 9.
Mục 11 không có task trong vòng này.

Mỗi lát cắt đi theo thứ tự dưới. Không viết code production trước test đỏ của lát đó.

## Plan

Xong khi architect và workflow này khớp mục 9. Không mở lại D0–D14.

## Test → Implement

JDK 25. Testcontainers tự bật Postgres. Không cần docker compose cho `./mvnw test`.

Lệnh một lát, sau khi đã có test class:

```bash
./mvnw -Dtest=TênTest test
```

`JAVA_HOME` trỏ JDK 25 nếu `java -version` máy không phải 25.

### 1. Schema và copy preference

Test đỏ trước: migration tạo bốn bảng; user có employee và một key email/push thành một dòng `notification_preference` đúng tenant; user không employee không có dòng; hai key biến khỏi `user_settings` và `setting_definitions`; `PlatformSettings` không còn hai hằng đó.

Rồi `crew migrate:create notification create_notification_schema` và sửa Java setting.

### 2. `notify` trước Firebase

Test gọi `NotificationService` trong transaction test, gateway không được gọi khi `SKIPPED`.

| Case | Kỳ vọng |
|---|---|
| Giao kênh rỗng | Message `SKIPPED`, không history, không event gửi |
| Thiếu template / thiếu param / không có bản `vi` | Từ chối, không insert |
| Locale người nhận không có bản | Dùng template `vi` |
| `path` không bắt đầu bằng `/` | 400, không insert |
| Key đã nằm trên history | Trả `message_id` cũ, không message mới |
| `channels` của caller | Thay `channel_default`, không union |

Template do test `JdbcTemplate` insert. Không seed trong Flyway.

### 3. Dispatcher và retry

`@MockitoBean FirebaseGateway`. Awaitility cho listener sau commit.

| Case | Kỳ vọng |
|---|---|
| MAIL tạo được doc | History có `message_id`, message đã xóa, doc id = message id |
| MAIL ném lỗi bốn lần | Không history; `next_attempt_at` lần lượt +2s, +30s, +60s; lần thứ tư `DEAD` |
| PUSH không token, MAIL đã xong, tập có IN_APP | History còn, `SKIPPED_NO_TOKEN` |
| MAIL lỗi, PUSH cũng lỗi | Không history |
| Data message ném lỗi sau history | History không bị xóa |
| Hai worker cùng message | Một claim thành `SENDING` |

Listener mail lỗi không ném ra ngoài. Test không phụ thuộc lịch thật 60 giây: gọi retry job với đồng hồ cố định hoặc nhích `next_attempt_at` về quá khứ rồi gọi job.

### 4. REST

`TestRestTemplate`, login JWT thật (cùng kiểu `AuthIntegrationTest`). Không thêm permission.

| Case | Kỳ vọng |
|---|---|
| Không token | 401 |
| `GET /api/notifications/me?tenantId=` | Chỉ chuông IN_APP của user, mới nhất trước |
| Tenant khác | Danh sách rỗng |
| `POST /me/{historyId}/read` | `read_at` trên `history.id` |
| Read-all, unread-count | Khớp số dòng `read_at` null |
| PUT preference | Ba cờ; lần gửi sau tôn trọng cờ |
| POST rồi DELETE push token | Gateway nhận upsert và xóa đúng token |

Không có `GET /history`, không API template.

### 5. README

`src/main/java/vn/crewlink/notification/README.md`: invariant, SPI, event `NotificationQueued`, bốn bảng, migration, REST, retry, cách chạy test. Ghi rõ producer nghiệp vụ chưa gắn.

## Review

Đối chiếu diff với architect:

- Không import `notification.internal` từ module khác.
- Không Firebase SDK trong `platform`.
- Không sửa `ContractService`, không query mới trên package gốc `iam`.
- Không cột `extras`, không status `SUCCESS` trên message.
- `./crew upgrade` không phải đường xóa hai key cũ.

## Verify

```bash
./mvnw clean verify
```

Xanh gồm `ModularityTests` và các test lát 1–4. Đỏ thì dừng, sửa trong scope mục 9, chạy lại. Không coi xong khi chỉ một lát xanh.

## Remember

- README module đã có ở lát 5.
- Một dòng trong mục 12 của spec: vòng build đã implement, mục 11 vẫn ngoài vòng.
- Không commit trừ khi được yêu cầu.

## Improve

Chỉ lỗi verify hoặc lệch spec trong mục 9. Không kéo `scanExpiry`, template `CONTRACT_EXPIRY`, hay API employee → user vào vòng này.
