# Audit — CO-27

Module `vn.crewlink.audit` ghi nhật ký nghiệp vụ **cùng transaction** với thay
đổi gốc. Public API `AuditTrail.record(tenantId, aggregateType, aggregateId,
action, changedFields)` nhận định danh và **tên trường**, không nhận giá trị
nhạy cảm. Actor lấy từ JWT đã xác thực; tác vụ hệ thống để null. Lỗi ghi
nhật ký làm rollback thay đổi nghiệp vụ, để hồ sơ không thể sửa mà thiếu log.

`V23__create_audit_entries.sql` tạo `audit_entries`: UUIDv7 từ `BaseEntity`,
tenant, loại/ID aggregate, hành động, danh sách trường đổi, user thao tác,
thời điểm. Trigger PostgreSQL cấm `UPDATE`/`DELETE`, kể cả khi code khác
vô tình gọi repository. Dữ liệu cũ không được backfill bằng actor giả.

Employee profile ghi `CREATED` và `UPDATED` (chỉ trường thực sự đổi), bao
gồm cờ hiển thị Social; không lưu số CCCD hoặc giá trị trước/sau. Các module
lương/hợp đồng sau này phải gọi API này trong transaction khi sửa dữ liệu.

`GET /api/audit/tenants/{tenantId}/records/{type}/{id}` yêu cầu JWT có
`AUDIT_READ` và grant COMPANY đúng tenant. Permission cấp cho ADMIN/HR qua
`AuditPermissions` sau `./crew upgrade`. Không có REST API sửa/xóa audit.
`AuditIntegrationTest` dùng JWT thật, PostgreSQL Testcontainers để kiểm tra
create/update hồ sơ, actor, tên trường, 401/403 và trigger bất biến. Chạy
`JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home ./mvnw clean verify`.

`GET /api/audit/tenants/{tenantId}/records` hỗ trợ tìm kiếm phân trang theo
`type`, `action`, `actorUserId`, `from`, `to`, `page` và `size` (tối đa 200
bản ghi/trang). Endpoint vẫn yêu cầu `AUDIT_READ` và grant COMPANY.
