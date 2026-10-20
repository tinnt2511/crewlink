# Module Chat — nhắn tin 1-1

Nhắn tin trực tiếp giữa hai tài khoản (`users.id`). REST dùng cho danh sách hội thoại, lịch sử, tìm kiếm;
WebSocket STOMP dùng cho realtime (tin mới, đã đọc, đang nhập, thu hồi). Push khi người nhận không mở
trang đi qua module `notification` (template `CHAT_MESSAGE`), chat không gọi Firebase trực tiếp.

Phụ thuộc: `platform` (`BaseEntity`, `NotificationService`), `iam` (`UserDirectory`), `storage` (`StorageService`,
`RecordFilePolicy`).

**Không phân quyền theo role:** mọi tài khoản đăng nhập được (JWT hợp lệ) đều dùng được chat. Ranh giới
truy cập nằm ở dữ liệu — chỉ thành viên hội thoại đọc/gửi được, chỉ nhắn được người cùng công ty.
Thứ tự module: đứng sau `notification` trong `module-order.txt` (FK tới `users`, push qua notification).

## Invariant

- Mỗi cặp người dùng có **đúng một** hội thoại. Lưu `user_a_id < user_b_id` theo thứ tự so sánh uuid của
  PostgreSQL (không dùng `UUID.compareTo` của Java vì so có dấu — xem `UserPair`). Tạo bằng
  `INSERT ... ON CONFLICT DO NOTHING` nên hai người bấm "Nhắn tin" cùng lúc không sinh hai hội thoại.
- Mỗi hội thoại có đúng 2 dòng `chat_participants` (trạng thái đã đọc / ẩn / tắt thông báo của từng người).
- Chỉ nhắn được cho tài khoản **tồn tại, ACTIVE, cùng công ty**. Khác công ty trả `404` như không tồn tại
  để không dò được tài khoản tenant khác; tài khoản chưa gắn nhân viên (không có tenant) không bị chặn theo
  công ty. Tài khoản bị khoá → `403`.
- Người ngoài hội thoại luôn nhận `404` (không phải `403`) để không lộ việc hội thoại tồn tại.
- Nội dung: TEXT, không rỗng, tối đa 4000 ký tự. `clientMsgId` tối đa 64 ký tự. `IMAGE`/`FILE` chỉ gửi qua
  endpoint `attachments` (gửi `type` khác TEXT vào `/messages` trả `400`).
- Ảnh/tệp: tối đa 10 MB; danh sách trắng theo đuôi — ảnh `jpg jpeg png gif webp` (phải đúng magic byte, ảnh giả
  trả `400`), tệp `pdf doc docx xls xlsx ppt pptx txt csv zip`. Content type do server gán từ đuôi, không tin
  client; cấm HTML/SVG/JS vì tệp được phục vụ inline từ origin backend. Chú thích (`content`) có thể rỗng.
  Tệp lưu `PRIVATE_SIGNED`, gắn `owner_module = 'CHAT'`, `owner_record_id = conversation_id`; `ChatFilePolicy`
  chỉ cho hai thành viên hội thoại đọc/ghi — **không** dùng `STORAGE_READ`/`STORAGE_WRITE` (người dùng thường không
  có `STORAGE_WRITE`, còn `STORAGE_READ` cho cả công ty xem). Tài khoản chưa gắn nhân viên (không tenant) không gửi
  được tệp. Thu hồi tin ẩn luôn `attachment` và không cấp link nữa; tệp vẫn nằm trong storage (storage cấm xoá tệp
  đã gắn hồ sơ).
- Thu hồi: chỉ người gửi, trong 24 giờ. Nội dung bị xoá khỏi DB (`content = ''`, `recalled_at` có giá trị);
  API trả `content = null`, `recalled = true`. Thu hồi lần hai không lỗi.
- Đã đọc: chỉ tiến lên. Đánh dấu tin cũ hơn tin đã đọc thì bỏ qua và không báo cho người kia.
  Người gửi coi như đã đọc tới tin của chính mình.
- Ẩn hội thoại chỉ có tác dụng tới khi có tin mới sau thời điểm ẩn — tin mới làm hội thoại tự hiện lại.
- Danh sách hội thoại chỉ gồm hội thoại đã có ít nhất một tin.

## Public API & Domain Event

| Type | Vai trò |
|---|---|
| `ChatMessageSent(messageId, conversationId, senderId, recipientId, occurredAt)` | Phát trong transaction gửi tin. Cố ý **không** mang nội dung tin để `event_publication` không giữ bản sao tin nhắn riêng tư — listener cần nội dung thì đọc lại Postgres |

Listener trong module: `ChatPushListener` (`@ApplicationModuleListener`) gọi
`NotificationService.notify` với template `CHAT_MESSAGE`, kênh PUSH, params `senderName`/`preview`
(120 ký tự, gộp khoảng trắng), data `{path: "/chat/{conversationId}"}`, idempotency `chat:message:{messageId}`.
Bỏ qua khi: người nhận tắt thông báo hội thoại (`is_muted`), tin đã bị thu hồi trước khi listener chạy
(tránh lộ nội dung), người nhận không có tenant (notification bắt buộc tenant). Lỗi notification chỉ ghi log,
không ném lại.

## Database

Migration `V54__create_chat_schema.sql` (module chat), template ở `V55__seed_chat_message_template.sql`
(module notification, theo cách `LEAVE_DECISION` được seed; ID dải `a3f00000-…` để không đụng `a360`–`a3d0` của
PR #72), đính kèm ở `V56__add_chat_attachments.sql`. `V53` nhường cho `V53__seed_producer_templates.sql` của PR #72.

| Bảng | Cột chính | Ghi chú |
|---|---|---|
| `chat_conversations` | `user_a_id`, `user_b_id`, `last_message_id`, `last_message_at` | Aggregate root `ChatConversation` extends `BaseEntity`. FK `users`. `CHECK (user_a_id < user_b_id)`, `UNIQUE (user_a_id, user_b_id)` |
| `chat_participants` | PK `(conversation_id, user_id)`, `last_read_message_id`, `hidden_at`, `is_muted` | Không extend `BaseEntity` vì không phải aggregate root, khoá tự nhiên là cặp hội thoại–người |
| `chat_messages` | `conversation_id`, `sender_id`, `content`, `type`, `recalled_at`, `file_id`, `file_name`, `file_content_type`, `file_size` | `ChatMessage` extends `BaseEntity` (UUIDv7). `CHECK type IN ('TEXT','IMAGE','FILE')`; `chk_chat_message_attachment`: TEXT không có tệp, IMAGE/FILE đủ thông tin tệp. `file_id` FK `stored_files`; `file_name` là tên gốc (storage làm sạch tên về ASCII) |

Index: `(conversation_id, created_at DESC, id DESC)` cho phân trang cursor; `chat_participants(user_id)`;
`chat_conversations(user_b_id)`. Phân trang so sánh theo cặp `(created_at, id)` để không bỏ sót tin cùng thời điểm.

Chưa có API bật/tắt thông báo hội thoại: cột `is_muted` đã có sẵn, endpoint sẽ thêm sau.

## REST API

Base `/api/chat`, mọi endpoint chỉ cần JWT hợp lệ (không cần permission). User hiện tại lấy từ `sub` của JWT.

| Method | Path | Body / query | Trả về |
|---|---|---|---|
| GET | `/contacts` | `q?` (≤ 100 ký tự, không phân biệt hoa thường/dấu), `page?` (0..10000), `size?` (1..50, mặc định 20) | `ContactPage {items, page, size, hasMore}` |
| GET | `/conversations` | — | `ConversationView[]` mới nhất trước |
| POST | `/conversations` | `{otherUserId}` | `ConversationView` (mở hoặc tạo) |
| GET | `/conversations/{id}/messages` | `before?` (messageId), `limit?` (1..100, mặc định 30) | `MessagePage {items (cũ → mới), nextBefore}` |
| GET | `/conversations/{id}/messages/search` | `q` (≤ 100 ký tự, `%`/`_` tìm như ký tự thường) | `MessageView[]` tối đa 50 |
| POST | `/conversations/{id}/messages` | `{content, type?, clientMsgId?}` | `201 MessageView` |
| POST | `/conversations/{id}/attachments` | multipart `file`, `caption?`, `clientMsgId?` | `201 MessageView` (IMAGE/FILE); `400` loại tệp/ảnh giả/rỗng; `413` quá 10 MB |
| GET | `/messages/{messageId}/attachment` | — | `AttachmentLink {url, expiresAt, fileName, contentType, sizeBytes}` — URL có chữ ký sống 10 phút |
| POST | `/conversations/{id}/read` | `{messageId}` | `204` |
| POST | `/conversations/{id}/hide` | — | `204` |
| POST | `/messages/{messageId}/recall` | — | `MessageView` |

Các API gửi/đọc/thu hồi qua REST vẫn đẩy sự kiện WebSocket như khi gửi qua STOMP.

DTO:

- `ChatContactView {id, fullName, avatarUrl, orgUnitName, positionTitle}` — danh bạ để chọn người nhắn. `id` là
  `users.id`, truyền thẳng làm `otherUserId` của `POST /conversations`. Chỉ gồm tài khoản ACTIVE đã gắn nhân viên,
  cùng công ty với người gọi (người gọi chưa gắn nhân viên thì không lọc công ty), không gồm chính mình, sắp theo tên.
  Phòng ban/chức danh lấy từ điều động chính (`is_primary`) đang hiệu lực. Không cần permission xem nhân viên vì chỉ
  lộ đúng những gì chat vốn hiện cho người nhận; không có phone/email. Tìm "nguyen" ra "Nguyễn" nhờ `translate()`
  của Postgres, không cần extension `unaccent`.

- `ConversationView {id, otherUser: {id, fullName, avatarUrl}, lastMessage, lastMessageAt, unreadCount, otherLastReadMessageId}`
  — `fullName` lấy từ nhân viên liên kết; tài khoản chưa gắn nhân viên hiện "Người dùng". Không trả phone/email.
- `MessageView {id, conversationId, senderId, recipientId, content, type, recalled, createdAt, clientMsgId, attachment}`
  — `attachment {fileName, contentType, sizeBytes}` với IMAGE/FILE, null với TEXT hoặc tin đã thu hồi. Không kèm URL:
  `<img>` không gửi được header Authorization nên client gọi `GET /messages/{id}/attachment` lấy signed URL (hết hạn
  thì gọi lại). Push của tin không chú thích hiện "📷 Đã gửi một ảnh" / "📎 {tên tệp}".

Lỗi qua `GlobalExceptionHandler` (ProblemDetail): `IllegalArgumentException` → 400,
`NoSuchElementException` → 404, `AccessDeniedException` → 403 (qua `ProblemDetailAccessDeniedHandler`).

## WebSocket (STOMP)

- Endpoint: `ws://localhost:8088/ws` (permitAll ở `SecurityConfig` vì trình duyệt không gắn header được lúc
  handshake). Origin cho phép: `crewlink.chat.ws.allowed-origins` (mặc định `*`; an toàn vì xác thực bằng
  bearer token trong khung CONNECT chứ không bằng cookie).
- CONNECT phải có header `Authorization: Bearer <accessToken>` (token của `/api/auth/login`); thiếu hoặc sai
  token thì server trả ERROR frame và đóng kết nối. Token chỉ kiểm lúc CONNECT.
- SUBSCRIBE chỉ được địa chỉ `/user/...`.

| Gửi lên | Payload |
|---|---|
| `/app/chat.send` | `{conversationId \| recipientId, content, type?, clientMsgId?}` |
| `/app/chat.read` | `{conversationId, messageId}` |
| `/app/chat.typing` | `{conversationId, typing}` |
| `/app/chat.recall` | `{messageId}` |

| Nhận về | Payload |
|---|---|
| `/user/queue/chat.messages` | `MessageView` — gửi cho cả người gửi (khớp `clientMsgId`, đồng bộ nhiều tab) và người nhận |
| `/user/queue/chat.recalled` | `MessageView` đã thu hồi |
| `/user/queue/chat.read` | `{conversationId, readerId, lastReadMessageId, notifyUserId}` |
| `/user/queue/chat.typing` | `{conversationId, userId, typing, notifyUserId}` |
| `/user/queue/chat.errors` | `{code: BAD_REQUEST\|NOT_FOUND\|FORBIDDEN\|INTERNAL_ERROR, message}` |

Ví dụ client (`@stomp/stompjs`):

```js
const client = new Client({
  brokerURL: 'ws://localhost:8088/ws',
  connectHeaders: { Authorization: `Bearer ${accessToken}` },
  onConnect: () => {
    client.subscribe('/user/queue/chat.messages', (f) => onMessage(JSON.parse(f.body)));
    client.publish({ destination: '/app/chat.send',
      body: JSON.stringify({ recipientId, content: 'Chào bạn', clientMsgId: crypto.randomUUID() }) });
  },
});
client.activate();
```

Giới hạn: dùng simple broker trong RAM của một instance. Chạy nhiều instance backend sau load balancer thì
phải chuyển sang broker relay (RabbitMQ/ActiveMQ) mới gửi được chéo instance. Cả app chỉ được có một
`@EnableWebSocketMessageBroker` — module khác cần WebSocket thì dùng chung `ChatWebSocketConfig`.

## Chạy thử local

```bash
./crew seed      # 4 tài khoản 0900000001..0900000004, mật khẩu Admin@123456
```

Push thật cần bật Firebase của module
notification (`CREWLINK_FIREBASE_ENABLED=true`) và client đã đăng ký token qua
`POST /api/notifications/me/push-tokens`.

## Kiểm thử

- `ChatServiceTest` (unit): cặp UUID theo thứ tự Postgres, mở/tạo hội thoại, chặn tự nhắn/khoá/khác công ty,
  gửi tin + phát `ChatMessageSent`, phân trang, thu hồi, đã đọc chỉ tiến lên, escape LIKE, danh bạ (lọc công ty,
  giới hạn size/page).
- `ChatPushListenerTest` (unit): command gửi notification, bỏ qua khi mute / đã thu hồi / không tenant, lỗi không lan ra, nội dung push cho ảnh/tệp không chú thích.
- `ChatIntegrationTest` (Testcontainers + JWT thật): luồng REST đầy đủ kiểm dữ liệu Postgres, push tới
  `notification_message`/`notification_history` (Awaitility), tài khoản không có permission vẫn chat được,
  400/401/403 (thu hồi tin người khác, nhắn tài khoản bị khoá)/404, WebSocket STOMP thật
  (nhận tin realtime, lỗi về `/user/queue/chat.errors`, CONNECT thiếu token bị từ chối), danh bạ (chỉ cùng công ty,
  bỏ tài khoản khoá, tìm không dấu, phòng ban/chức danh, phân trang, 400/401).
  Đính kèm: ảnh/PDF lưu `PRIVATE_SIGNED` gắn `CHAT`, người nhận tải đúng byte qua signed URL, người ngoài
  `404`, chặn HTML/ảnh giả (`400`), quá 10 MB (`413`), thu hồi ẩn tệp và không cấp link.

```bash
./mvnw test -Dtest='ChatServiceTest,ChatPushListenerTest,ChatIntegrationTest,ModularityTests'
./mvnw clean verify
```
