# Platform (`vn.crewlink.platform`)

`platform` hợp nhất ba module trước đây: `shared`, `setting`, `upgrade`.
Đây là một module Spring Modulith, không phụ thuộc Java vào module nghiệp vụ.
Các module hiện có: **platform, iam, organization, employee, storage, graph**.

## Trách nhiệm và API

| Nhóm | Public API / thành phần chính |
|---|---|
| Hạ tầng chung | `BaseEntity`, `InvalidCredentialsException`, `RequiredModules`, `GlobalExceptionHandler` |
| Settings | `SettingKey`, `SettingPatch`, `SettingRegistry`, `SettingService`, `SettingScope`, `SettingType`, `SettingResponse`, `PlatformSettings` |
| Upgrade | `UpgradePatch`, `UpgradeTask`, `UpgradeService`, `SettingUpgradeService`, `UpgradeApplication` |
| Bootstrap DB | `DynamicFlywayMigrationConfig`, `ModularDatabaseSeederRunner`, `ModuleDependencyValidator` |

Public API nằm ở package gốc `vn.crewlink.platform`. `platform.internal` chứa
controller, service triển khai, entity/repository và cache settings; module
khác không được import. Module có `allowedDependencies` phải khai báo
`platform` để dùng API. Module platform không mở toàn bộ internal như shared cũ.

IAM giữ `PermissionDefinition`, `PermissionPatch`, `PermissionUpgradeService`.
`PermissionPatch` kế thừa marker `UpgradePatch`; `PermissionUpgradeService`
triển khai `UpgradeTask`. Platform chỉ biết các interface này, tránh vòng
phụ thuộc khi IAM cũng dùng `BaseEntity` từ platform.

## Luồng upgrade

```bash
./crew upgrade
# Entry point: vn.crewlink.platform.UpgradeApplication
```

CLI dùng context riêng chỉ kết nối PostgreSQL. Sau Flyway, nó khám phá các
`UpgradePatch` và `UpgradeTask`, gọi tác vụ theo tên trong một transaction
chung có advisory lock. `Result.counts()` trả số khai báo đã xử lý theo tên
tác vụ (`permissions`, `settings`). Tên tác vụ trùng bị từ chối trước khi ghi.

Không thay đổi REST API `/api/settings/me`, `/api/settings/tenant`, cơ chế
JWT/RBAC, các mã permission/setting hoặc giá trị tenant/user đang sử dụng.
Platform không phát domain event và không có projector Neo4j riêng.

## Schema và tương thích DB cũ

- V3 (outbox), V8 (tenant/user settings), V10 (setting definitions) chuyển
  nguyên nội dung sang `resources/vn/crewlink/platform/db/migration`.
  Tên/version/checksum được giữ nguyên, Flyway không chạy lại migration cũ.
- V12 chuyển `module_name` từ shared/setting/upgrade sang platform trong
  catalog settings/permissions. Không đổi code, UUID, role grants hoặc override.
- `PlatformSettings` sở hữu bốn tùy chọn theme, locale, email và push.
  Employee/Organization tiếp tục sở hữu các settings nghiệp vụ của mình.
- Với DB cũ: chạy `crew upgrade` trước khi khởi động bản app mới. Không reset
  DB hoặc sửa thủ công lịch sử Flyway. Đây là thay đổi Java package; module
  mở rộng phải sửa import cũ sang `vn.crewlink.platform` và biên dịch lại.

## Tài liệu chi tiết

- [Khai báo permissions/settings và chính sách upgrade](upgrade.md)
- [Settings: danh mục, REST, DB và fallback](setting.md)
- [Base entity, migration, lỗi và module dependencies](shared.md)

## Kiểm thử

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
./mvnw clean verify
```

Các test ở `src/test/java/vn/crewlink/platform`: settings REST với JWT,
registry, upgrade CLI độc lập, rollback/idempotency, tác vụ upgrade qua SPI,
nâng cấp catalog legacy và giữ checksum/override. `ModularityTests` kiểm tra
không phát sinh dependency cycle hoặc import vào internal của module khác.


## Lỗi nghiệp vụ dùng chung

`GlobalExceptionHandler` ánh xạ IllegalArgumentException thành 400,
NoSuchElementException thành 404 và DataIntegrityViolationException thành 409.
Lỗi ràng buộc DB trả thông báo chung, không trả tên bảng/SQL hoặc dữ liệu nhạy cảm.
Các endpoint được kiểm thử qua JWT thật trong `CoreIssuesIntegrationTest`.
Migration integration test so sánh checksum của V1–V11 theo version thay vì
coi V12 luôn là migration cuối, cho phép thêm migration module mới mà vẫn bảo vệ lịch sử.

### Lỗi xung đột quy tắc nghiệp vụ

`BusinessConflictException` dùng khi dữ liệu đầu vào hợp lệ nhưng thao tác
xung đột trạng thái hiện có (ví dụ không thể hủy tài khoản nhận lương chính
khi còn tài khoản khác). `GlobalExceptionHandler` trả `ProblemDetail` HTTP
409 với thông điệp nghiệp vụ, bên cạnh handler 409 cho ràng buộc DB.
