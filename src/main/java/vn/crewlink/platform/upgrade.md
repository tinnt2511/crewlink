# Platform Upgrade — khai báo permissions/settings theo module

Mỗi module sở hữu các class `*Permissions` và `*Settings`. Chúng là bean
triển khai API `PermissionPatch` (IAM) hoặc `SettingPatch` (Platform).
Thêm/sửa khai báo trong Java rồi chạy:

```bash
cd crewlink
./crew upgrade
# Hoặc crew upgrade nếu đã cài CLI bằng crew setup
# Từ workspace SDH: make upgrade
```

Không cần migration SQL riêng cho mỗi permission/key mới. Flyway vẫn quản lý
schema; V5/V6/V9 cũ vẫn được giữ để nâng cấp DB đang sử dụng an toàn.

## Khai báo permission

Ví dụ thêm vào `EmployeePermissions.permissions()`:

```java
new PermissionDefinition("EMPLOYEE_EXPORT", "Xuất danh sách nhân viên", Set.of(Roles.ADMIN, Roles.HR))
```

`PermissionDefinition(code, name, roles)` yêu cầu mã in hoa dạng
`RESOURCE_ACTION` (tối đa 100 ký tự), tên không rỗng (tối đa 255 ký tự), và tập
role code đã có trong DB. Mọi permission mới luôn được tự động gán cho `ADMIN`
để quản trị viên có thể nhìn thấy và tiếp tục phân quyền; các role nghiệp vụ
khác vẫn khai báo rõ trong `PermissionDefinition`.

Class của module mới có cấu trúc:

```java
package vn.crewlink.report;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;

@Component
public class ReportPermissions implements PermissionPatch {
    public static final String REPORT_READ = "REPORT_READ";

    @Override
    public String module() { return "report"; }

    @Override
    public List<PermissionDefinition> permissions() {
        return List.of(new PermissionDefinition(REPORT_READ, "Xem báo cáo", Set.of(Roles.ADMIN, Roles.HR)));
    }
}
```

Bảo vệ endpoint bằng `@PreAuthorize("hasAuthority('REPORT_READ')")`.
Sau upgrade, đăng nhập lại hoặc refresh JWT để nhận claim quyền mới. Frontend
vẫn dùng `hasPermission(code)`; backend chịu trách nhiệm kiểm tra thật.

## Khai báo setting

Ví dụ class riêng cho module mới (ví dụ này chưa được cài vào ứng dụng):

```java
package vn.crewlink.report;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.*;

@Component
public class ReportSettings implements SettingPatch {
    public static final SettingKey<Integer> PAGE_SIZE = new SettingKey<>(
            "report.page_size", Integer.class, 50, SettingScope.TENANT,
            SettingType.INTEGER, "Số dòng mặc định mỗi trang báo cáo");

    @Override
    public String module() { return "report"; }

    @Override
    public List<SettingKey<?>> settings() { return List.of(PAGE_SIZE); }
}
```

Inject `SettingService` rồi đọc `settingService.getTenantSetting(tenantId,
ReportSettings.PAGE_SIZE)`. `SettingRegistry` tự thu thập các patch khi app
khởi động, nên key xuất hiện trong API GET theo scope. Không đăng ký bằng
static initializer và không sửa `SettingKey.java` khi thêm key.

Các kiểu hỗ trợ: `String/STRING`, `Integer/INTEGER`, `Boolean/BOOLEAN`,
`BigDecimal/DECIMAL`. Default phải đúng kiểu, không null. Scope khai báo là
`TENANT` hoặc `USER`; `SYSTEM` chỉ là nguồn fallback. JSON chưa được hỗ trợ.
Mã key dùng chữ thường, số, dấu chấm/gạch dưới, tối đa 100 ký tự.

## Khám phá module và ranh giới

- Đặt class dưới `vn.crewlink.<module>`, thêm `@Component`, triển khai SPI.
  Không cần sửa danh sách module ở lệnh upgrade.
- Module dùng `PermissionPatch` cần phụ thuộc API công khai `iam`; dùng
  `SettingPatch` cần `platform`. Nếu có `allowedDependencies`, thêm các tên đó.
- Patch phải là khai báo thuần, không inject repository/service nghiệp vụ:
  context upgrade không nạp web, Redis, storage client, JPA hay Neo4j.
- Có thể có nhiều patch trong một module, nhưng code phải duy nhất toàn ứng dụng.
- `PermissionUpgradeService`, `SettingUpgradeService` cung cấp API đồng bộ;
  `UpgradeService` phối hợp trong cùng transaction PostgreSQL và dùng advisory
  lock để tuần tự hóa các tiến trình upgrade đồng thời.

## Thứ tự và chính sách đồng bộ

1. Compile source hiện tại. Lỗi compile → lệnh thất bại, không chạy upgrade.
2. Khởi tạo context CLI, đọc `application.yml` cùng các biến `DB_HOST`,
   `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` như ứng dụng.
3. Flyway chạy tất cả migration chưa áp dụng; lỗi migration → dừng.
4. Nạp và kiểm tra khai báo; đồng bộ permissions, role_permissions và
   setting_definitions trong **một transaction**.
5. In số khai báo đã xử lý, đóng context và thoát. Lỗi trả exit code khác 0.

Đây là patch khai báo **repeatable**, không phải patch version chạy đúng một
lần. Chạy lại không tạo bản ghi trùng nhưng có thể cập nhật `updated_at`.

| Dữ liệu | Chính sách |
|---|---|
| Permission mới | Insert UUID mới và module owner |
| Permission cũ | Giữ UUID, cập nhật tên; legacy owner NULL được nhận bởi module khai báo |
| Role grants | Bổ sung các liên kết khai báo còn thiếu; không tự thu hồi liên kết cũ |
| Setting mới | Insert metadata/default vào `setting_definitions` |
| Setting cũ | Cập nhật description/default; đổi owner/type/scope bị từ chối |
| Tenant/user overrides | Không đọc/ghi trong upgrade; giữ nguyên giá trị |
| Xóa khỏi class | Không xóa DB, không tự thu hồi quyền; cần migration có chủ đích |

Role grants khai báo lại sẽ được thêm lại nếu đã bị gỡ thủ công. Không dùng
patch này để quản lý ngoại lệ phân quyền của từng khách hàng. Đổi mã được coi
là thêm mã mới; chuyển đổi/xóa dữ liệu cũ cần migration riêng.

Danh mục trong code là nguồn cho runtime/default; DB `setting_definitions`
lưu bản đồng bộ của khai báo. Sửa trực tiếp bảng này không thay đổi default
trong ứng dụng. Chạy upgrade trước khi chạy phiên bản app mới; app đang chạy
cần restart/deploy để nhận class mới. Web startup không tự gọi upgrade.

Các thay đổi schema đã commit bởi Flyway không bị rollback khi đồng bộ patch
thất bại; transaction rollback chỉ bao gồm dữ liệu permissions/settings.

## Schema và kiểm thử

- V10 (`platform`): tạo `setting_definitions`, code PK, module_name,
  value_type, scope, default_value, description, created_at, updated_at.
- V11 (`iam`): thêm `permissions.module_name`, nullable cho dữ liệu legacy.
- Luồng upgrade không có REST endpoint, domain event hoặc projector riêng.

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
./mvnw -Dtest=UpgradeIntegrationTest,SettingKeyTest,SettingIntegrationTest,ModularityTests test
./mvnw clean verify
```

Test kiểm tra context CLI độc lập, khám phá nhiều module, chạy lại an toàn,
giữ UUID/override, ghi default mới, role không tồn tại, trùng mã, xung đột
owner/type/scope và rollback toàn bộ patch khi có lỗi.

## Platform và tác vụ upgrade

Platform chỉ phụ thuộc `UpgradePatch`/`UpgradeTask` của chính nó; IAM cung cấp
tác vụ permissions qua SPI. Các tác vụ được sắp theo tên và chạy trong cùng
transaction. Chi tiết hợp nhất package và tương thích DB tại [README](README.md).
