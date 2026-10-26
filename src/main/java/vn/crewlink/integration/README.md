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

## Máy chấm công ZKTeco (AT-01) — giao thức push ADMS/iclock

Máy tự gọi về server (cấu hình trên máy: *Cloud Server / ADMS* → địa chỉ + cổng của backend, **HTTP**, không cần đường dẫn). Các endpoint cố định, **không dùng JWT** (`/iclock/**` nằm trong `PUBLIC_PATHS`), phản hồi `text/plain`:

| Máy gọi | Việc backend làm |
|---|---|
| `GET /iclock/cdata?SN=..&options=all` | Bắt tay: trả cấu hình (`TransFlag=TransData AttLog`, `Realtime=1`, `TransTimes`…), cập nhật `last_seen_at` |
| `POST /iclock/cdata?SN=..&table=ATTLOG` | Nhận log chấm công, mỗi dòng `PIN<tab>yyyy-MM-dd HH:mm:ss<tab>status<tab>verify…`; trả `OK:<số dòng đã xử lý>` |
| `POST /iclock/cdata?table=OPERLOG\|ATTPHOTO\|USERINFO…` | Trả `OK` và **bỏ qua** (không lưu ảnh/sinh trắc) |
| `GET /iclock/getrequest`, `POST /iclock/devicecmd` | Trả `OK` (chưa gửi lệnh nào xuống máy) |

**Xác thực** (máy không gửi được header/JWT): số serial `SN` phải được đăng ký, máy phải `enabled`, và nếu có `allowed_ips` thì IP kết nối (`getRemoteAddr`, không tin `X-Forwarded-For`) phải khớp (IP đơn lẻ hoặc CIDR). Máy lạ/tắt/sai IP đều nhận `403 Unauthorized` như nhau. **SN là bí mật yếu** — nên đặt `allowed_ips` hoặc cho máy đi qua VPN/mạng nội bộ, và nếu đứng sau reverse proxy thì proxy phải giữ IP gốc ở tầng mạng. Dùng HTTPS tùy firmware (nhiều máy cũ chỉ hỗ trợ HTTP).

**Xử lý log** (`ZkReceiverService`, cố ý không `@Transactional` bao ngoài — mỗi dòng một transaction): ghi log thô bất biến vào `integration_zk_events` (unique `device, PIN, thời điểm` nên máy gửi lại không tạo trùng), ghép PIN → nhân viên (bảng `integration_zk_pins`, nếu không có thì khớp PIN với **mã nhân viên**), tính chiều vào/ra rồi gọi `AttendanceIngest.ingest` (nguồn `DEVICE`, id sự kiện `zk-<SN>-<PIN>-<epoch>`), nên mọi luật hiện có áp dụng: công trình phải khớp điều động, chỉ nhận log trong 7 ngày gần nhất. Kết quả mỗi dòng: `ACCEPTED`, `UNMATCHED` (PIN chưa gắn nhân viên) hoặc `REJECTED` (kèm lý do). **Máy luôn nhận `OK`** kể cả khi dòng bị từ chối, vì máy sẽ gửi lại mãi nếu nhận lỗi; HR xử lý qua danh sách log. Dòng sai định dạng chỉ được ghi log cảnh báo. Log nhận được còn ghi id máy vào `kiosk_id` của log chấm công (không phải `deviceId`), để đồ thị liên kết nhân viên với máy chấm công mà không coi máy là "thiết bị dùng chung".
- Chiều: `direction_mode = STATUS` theo mã máy (0/3/4 = vào, 1/2/5 = ra, mã khác bị từ chối); `AUTO_TOGGLE` dành cho máy gửi 0 cho mọi lần chấm — đảo chiều so với lần chấm gần nhất trong 16 giờ, không có thì là vào.
- Giờ trên máy là giờ địa phương không kèm múi giờ; dùng `timezone` của máy hoặc `company.timezone` của tenant. Máy lệch giờ lệch cả công; log tương lai quá 5 phút bị từ chối.
- Log nhận xong kích hoạt tính lại công ngày như mọi chấm công khác (`AttendancePunchAccepted`).

REST quản trị (`/api/integrations/tenants/{tenantId}/zk`): `GET/POST /devices`, `PUT /devices/{id}` (`INTEGRATION_MANAGE`); `GET/POST /pins`, `DELETE /pins/{pin}`, `GET /events?from&to&result=`, `POST /events/reprocess` (`INTEGRATION_INGEST`; reprocess thử lại các log `UNMATCHED` sau khi gắn PIN, log quá 7 ngày sẽ thành `REJECTED`). Thiết bị trả `online` nếu có liên lạc trong 30 phút gần nhất. Migration `V42__create_zkteco_devices.sql`.

**Chưa làm / chưa kiểm chứng với phần cứng**: giao thức được viết theo tài liệu ADMS phổ biến và chỉ thử bằng request giả lập; firmware khác nhau có thể gửi định dạng khác (ví dụ `OPERLOG`, ảnh, mã hóa `Encrypt=1`), cần thử trên máy thật. Chưa có: gửi lệnh xuống máy (đồng bộ giờ, thêm/xóa người dùng), nhận ảnh chấm công, nhập/sửa log tay khi log bị từ chối (đã có ở module attendance — HR nhập log MANUAL, AT-08), cảnh báo máy mất kết nối > 30 phút (mới có cờ `online`), Hikvision/Camera AI, Wifi/QR. Test: `IpAllowListTest`, `ZkIntegrationTest`.
