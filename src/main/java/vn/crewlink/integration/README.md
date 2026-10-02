# Integration — API nhập/xuất và webhook

Module nối hệ thống ngoài với CrewLink. Thiết bị/giao thức chưa chốt nên không có driver máy chấm công giả. Các adapter xác thực nguồn có thể gọi `AttendanceIngest` ở root module attendance, hoặc dùng REST với JWT và permission `INTEGRATION_INGEST` trong scope COMPANY. Sự kiện chấm công được chuẩn hóa với `tenantId`, `employeeId`, `workSiteId`, `source` (FACE/WIFI/QR/DEVICE), `direction`, `externalEventId` và `occurredAt` ISO-8601. Ràng buộc unique `(tenant_id, source, external_event_id)` trong attendance bảo đảm retry idempotent; mã sự kiện cũ với nội dung khác trả 409. Attendance kiểm tra công trình hiệu lực và từ chối ghi vào tháng đã chốt.

## REST API

- `POST /api/integrations/tenants/{tenantId}/attendance/events`: `INTEGRATION_INGEST`, COMPANY; nhận sự kiện JSON và trả `id` của punch.
- `POST /api/integrations/tenants/{tenantId}/attendance/import`: `INTEGRATION_INGEST`, COMPANY; multipart `file` XLSX ≤5 MB, một sheet, ≤1000 dòng. Header cố định: `employeeId`, `workSiteId`, `source`, `direction`, `externalEventId`, `occurredAt`. Ô công thức không được thực thi; toàn batch trong một transaction.
- `GET /api/integrations/tenants/{tenantId}/attendance/export?from=&to=`: `INTEGRATION_EXPORT`, COMPANY; tải XLSX tối đa 366 ngày và 100000 dòng. Các ô chỉ chứa định danh/thời điểm, không chứa GPS. Khoảng ngày tính theo timezone tenant (`company.timezone`).
- `POST /api/integrations/tenants/{tenantId}/webhooks`: `INTEGRATION_MANAGE`, COMPANY; đăng ký `eventType=attendance.punch.accepted`, `targetUrl` HTTPS. Secret được trả một lần lúc tạo.
- `GET /api/integrations/tenants/{tenantId}/webhooks`: `INTEGRATION_MANAGE`, COMPANY; liệt kê metadata không lộ secret.
- `PUT /api/integrations/tenants/{tenantId}/webhooks/{id}/disable`: `INTEGRATION_MANAGE`, COMPANY.
- `GET /api/integrations/tenants/{tenantId}/webhooks/{id}/deliveries`: `INTEGRATION_MANAGE`, COMPANY; trạng thái phát/giao lại.

## Webhook và dữ liệu

Migration `V30__webhook_subscriptions_deliveries.sql` tạo subscription và delivery queue. Khi `AttendancePunchAccepted` được phát trong transaction chấm công, `@ApplicationModuleListener` sau commit thêm delivery vào PostgreSQL; retry đẩy HTTPS theo lịch, tối đa 8 lần, không theo redirect. Payload chỉ chứa `eventId`, `eventType`, `tenantId`, `punchId`, `occurredAt`; không chứa GPS. Header `X-CrewLink-Event-Id` để consumer deduplicate và `X-CrewLink-Signature: sha256=<HMAC-SHA256 hex>` ký trên body UTF-8. Delivery là at-least-once, consumer phải idempotent. Cần cấu hình `crewlink.integration.webhook-allowed-hosts` (comma-separated exact domain) và `crewlink.integration.webhook-encryption-key` (Base64 32 byte) trước khi đăng ký; mặc định không cho phép host. Khóa riêng mỗi subscription mã hóa AES-GCM khi lưu. Dispatcher phân giải host và từ chối loopback/private/link-local. Chỉ cấu hình host đáng tin cậy; không dùng IP hay URL HTTP.

## Kiểm thử

`IntegrationApiTest` dùng TestRestTemplate + JWT thật để kiểm tra nhận sự kiện, retry idempotent, XLSX, subscription và outbox. Chạy đầy đủ bằng `JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home ./mvnw clean verify`.
