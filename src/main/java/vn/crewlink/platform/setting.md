# Platform Settings — khai báo cấu hình mới

`SettingKey<T>` là kiểu khai báo; mỗi module sở hữu danh mục riêng qua `SettingPatch`.
PostgreSQL lưu catalog đã đồng bộ và giá trị override.
Không cần migration hoặc seed cho mỗi key mới nếu dùng schema hiện có.

## 1. Khai báo theo module rồi chạy upgrade

Mỗi module có class `@Component implements SettingPatch`, khai báo các hằng
`SettingKey<T>` rồi trả chúng từ `settings()`. `module()` là tên owner.
Xem ví dụ hoàn chỉnh tại [hướng dẫn upgrade](upgrade.md).

```bash
./crew upgrade
```

`SettingRegistry` được inject vào service/controller và tự thu thập patch,
kiểm tra trùng mã, trả danh mục sắp theo code. Không còn static registry hoặc
các hằng nghiệp vụ trong `SettingKey`; không cần sửa class chung khi thêm key.

| Module sở hữu | Class | Settings |
|---|---|---|
| employee | `EmployeeSettings` | Bán kính chấm công, cho phép ngoài bán kính |
| organization | `OrganizationSettings` | Múi giờ công ty |
| platform | `PlatformSettings` | Theme, locale, email/push notifications |

Các cấu hình chấm công tạm thuộc employee vì chưa có module attendance.
Khi tách module cần migration chuyển owner trong catalog có chủ đích.
Các kiểu hỗ trợ: String/STRING, Integer/INTEGER, Boolean/BOOLEAN,
BigDecimal/DECIMAL; JSON bị từ chối cho đến khi có codec. Default phải đúng
kiểu, không null. Scope phải là USER hoặc TENANT.

## 2. Đọc và ghi trong Java

Inject `SettingService` qua constructor, chỉ dùng public API của module:

```java
boolean enabled = settingService.get(tenantId, userId, PlatformSettings.NOTIFICATION_EMAIL_ENABLED);
settingService.setUserSetting(userId, PlatformSettings.USER_THEME, "dark");
// Trong module organization:
settingService.setTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE, "Asia/Ho_Chi_Minh");
```

Thứ tự đọc: User → Tenant → default khai báo trong code. User preference gắn
với userId, không tách theo tenant. Scope hiện phân nhóm danh mục; service
chưa kiểm tra scope/miền giá trị khi ghi. Caller phải truyền đúng kiểu/scope.
Parse boolean chỉ nhận true/false; chuỗi rỗng fallback default.

Upgrade lưu metadata/default vào `setting_definitions`, không tạo override
cho từng tenant/user và không ghi đè cấu hình đã lưu. Runtime dùng class đã
load; sửa catalog bằng SQL không thay default trong code.

## 3. REST API hiện có

Tất cả request cần JWT; `/me` lấy userId từ subject của JWT.

| Method | Path | Quyền / body |
|---|---|---|
| GET | `/api/settings/me?tenantId=<uuid>` | Đăng nhập; tenantId tùy chọn |
| PUT | `/api/settings/me` | Đăng nhập; `{"key":"user.theme","value":"dark"}` |
| GET | `/api/settings/tenant?tenantId=<uuid>` | `ORG_UNIT_READ` hoặc `EMPLOYEE_READ` |
| PUT | `/api/settings/tenant` | `ORG_UNIT_WRITE` hoặc `EMPLOYEE_ASSIGNMENT_WRITE`; body có tenantId/key/value |

Ví dụ body cấu hình tenant:

```json
{"tenantId":"<uuid>","key":"attendance.default_radius_m","value":300}
```

Response GET: danh sách `SettingResponse(key, value, type, resolvedFrom,
description)`; PUT trả `status`/`message`. Chưa có endpoint reset/delete,
effective hoặc definitions. Chưa có quyền `SETTING_READ`/`SETTING_WRITE` riêng.
Kiểm tra quyền hiện là RBAC, chưa giới hạn dữ liệu theo tenant của caller.

## 4. Danh mục hiện có

| Key | Kiểu | Scope | Default |
|---|---|---|---|
| `attendance.default_radius_m` | INTEGER | TENANT | 200 |
| `attendance.allow_outside_radius` | BOOLEAN | TENANT | false |
| `company.timezone` | STRING | TENANT | Asia/Ho_Chi_Minh |
| `user.theme` | STRING | USER | system |
| `user.locale` | STRING | USER | vi |
| `notification.email.enabled` | BOOLEAN | USER | true |
| `notification.push.enabled` | BOOLEAN | USER | true |

## 5. Lưu trữ và kiểm tra khi bổ sung

V10 tạo `setting_definitions` (code PK, module_name, value_type, scope,
default_value, description, timestamps). `SettingUpgradeService` đồng bộ bảng
này; `UpgradeService` gọi service trong transaction chung với permissions.

Migration `V8__create_setting_schema.sql` tạo `tenant_settings` (unique
`tenant_id, setting_key`) và `user_settings` (unique `user_id, setting_key`).
Cả hai có UUID id, setting_value TEXT, value_type, created_at, updated_at.
Redis cache theo owner/key, TTL 24 giờ; lỗi Redis fallback về DB. Ghi hiện
cập nhật cache trong transaction, chưa đồng bộ riêng sau commit. Không phát
domain event và không có projector Neo4j.

Khi thêm key: test default, parse đúng kiểu, override và xuất hiện trong GET
đúng scope; cập nhật bảng danh mục ở trên. Không đổi code của key đang sử dụng
nếu chưa có migration chuyển dữ liệu cũ. Không lưu secret trong settings trả
cho client; dùng biến môi trường/cấu hình triển khai cho credential.

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
./mvnw -Dtest=SettingKeyTest,SettingIntegrationTest test
./mvnw clean verify
```
