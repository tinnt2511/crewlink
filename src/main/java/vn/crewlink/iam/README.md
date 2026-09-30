# Module: IAM & Bảo Mật (`vn.crewlink.iam`)

## I. Giới Thiệu & Bối Cảnh Nghiệp Vụ
Module **IAM** (Identity & Access Management) chịu trách nhiệm xác thực và phân quyền cho toàn bộ hệ thống CrewLink:
- **Đăng nhập số điện thoại + Argon2id**: Sử dụng số điện thoại định danh trên bảng `users` (tách biệt với contact phone của hồ sơ nhân viên).
- **JWT Authentication**: Access Token (HS256, hạn 15 phút) tự phát hành qua Nimbus, không phụ thuộc Identity Provider ngoài (ADR-002: single-tenant).
- **Refresh Token Xoay Vòng (Rotation)**: Refresh Token được lưu trong DB, tự động hủy và cấp mới khi gọi refresh; tự động phát hiện và thu hồi toàn bộ phiên nếu phát hiện tái sử dụng token cũ (*Reuse Guard*).
- **RBAC (Role-Based Access Control)**: Phân quyền theo mã quyền (*Permissions*) qua `@PreAuthorize("hasAuthority('...')")`.

---

## II. Public API & Type Dùng Chung
Các type dưới đây là triển khai nội bộ; modifier `public` chỉ phục vụ truy cập giữa các sub-package của IAM. Module khác không được import chúng:
- `vn.crewlink.iam.internal.user.User`, `UserRepository` (public giữa các sub-package `internal`).
- `vn.crewlink.iam.internal.role.Role`, `Permission`, `RoleAssignment`.

---

## III. Chi Tiết Triển Khai Nội Bộ (`*.internal`)

### 1. Cấu Trúc Sub-packages:
- `iam.internal.security`: `SecurityConfig`, `JwtService`, `JwtConfig`, `PasswordEncoderConfig` (Argon2id), `ProblemDetailAuthenticationEntryPoint`, `ProblemDetailAccessDeniedHandler`.
- `iam.internal.auth`: `AuthController`, `AuthService`, `LoginRequest`, `RefreshRequest`, `TokenPairResponse`, `RefreshToken`, `RefreshTokenRepository`.
- `iam.internal.user`: `User`, `UserRepository`.
- `iam.internal.role`: `Role`, `Permission`, `RoleAssignment`, `RoleRepository`, `PermissionRepository`, `RoleAssignmentRepository`.

### 2. Database Schema & Tables:
- **`users`** (`V4__create_iam_schema.sql`): `id` (UUID), `phone` (VARCHAR 30 UNIQUE), `password_hash` (TEXT), `employee_id` (UUID), `status` (`ACTIVE`, `LOCKED`).
- **`roles`** (`V4__create_iam_schema.sql`): `id`, `code` (`ADMIN`, `HR`, `MANAGER`, `EMPLOYEE`), `name`.
- **`permissions`** (`V4__create_iam_schema.sql`): `id`, `code` (vd: `ORG_UNIT_READ`, `EMPLOYEE_WRITE`), `name`.
- **`role_permissions`** (`V4__create_iam_schema.sql`): Bảng liên kết Role ↔ Permission.
- **`role_assignments`** (`V4__create_iam_schema.sql`): Gán Role cho User kèm `scope_type` (`COMPANY`, `ORG_UNIT`, `WORK_SITE`, `SELF`), `scope_id`, `valid_from`, `valid_to`.
- **`refresh_tokens`** (`V4__create_iam_schema.sql`): `id`, `user_id`, `token_hash`, `expires_at`, `revoked_at`, `replaced_by_token_id`.

### 3. REST API Endpoints:

| Method | Path | Quyền Yêu Cầu | Mô Tả |
|---|---|---|---|
| `POST` | `/api/auth/login` | Public | Đăng nhập bằng `phone` + `password`, trả về access & refresh token |
| `POST` | `/api/auth/refresh` | Public | Đổi refresh token lấy cặp token mới (xoay vòng token) |
| `POST` | `/api/auth/logout` | Authenticated | Thu hồi refresh token hiện hành |

---

## IV. Xử Lý Lỗi Bảo Mật Chuẩn RFC 7807

Lỗi 401 (Unauthorized) và 403 (Forbidden) được bắt tại Security Filter Chain và trả về định dạng `ProblemDetail`:
- **401**: `ProblemDetailAuthenticationEntryPoint`
- **403**: `ProblemDetailAccessDeniedHandler`

---

## V. Hướng Dẫn Kiểm Thử

- **Integration Test**: `vn.crewlink.iam.AuthIntegrationTest`
- Kiểm tra các luồng:
  - Đăng nhập đúng/sai mật khẩu
  - Refresh token xoay vòng
  - Phát hiện và chặn reuse refresh token cũ
  - Đăng xuất

## VI. Cách khai báo permission mới

Mỗi module sở hữu class `@Component implements PermissionPatch`: `module()`
trả tên owner và `permissions()` trả `List<PermissionDefinition>`. Khai báo
`code`, `name`, `Set<String> roles` trong class, sau đó chạy `./crew upgrade`.
Không cần tạo SQL migration chỉ để thêm permission. Ví dụ đầy đủ và chính
sách đồng bộ tại [README Upgrade](../platform/upgrade.md).

Các class hiện tại: `EmployeePermissions`, `OrganizationPermissions`,
`StoragePermissions`. Chúng khai báo lại các quyền cũ; upgrade giữ nguyên UUID,
cập nhật tên/module owner và thêm role grants còn thiếu. V5/V6/V9 được giữ
nguyên cho tương thích; V11 thêm `permissions.module_name`.

Thêm `@PreAuthorize("hasAuthority('CODE')")` ở endpoint cần bảo vệ, rồi đăng
nhập lại/refresh JWT sau upgrade. Quyền mới không tự gán cho ADMIN: phải khai
báo role rõ ràng. Role phải tồn tại trước; patch không tạo role hoặc user.
Xóa quyền/role khỏi class không tự thu hồi dữ liệu trong DB. Test 401/403 và
luồng được cấp quyền; chạy `./mvnw clean verify` trước khi hoàn tất.

### Ma trận role/permission hiện tại

| Permission | ADMIN | HR | MANAGER | EMPLOYEE |
|---|---|---|---|---|
| EMPLOYEE_ASSIGNMENT_READ | ✓ | ✓ | ✓ | ✓ |
| EMPLOYEE_ASSIGNMENT_WRITE | ✓ | ✓ | ✓ | — |
| ORG_UNIT_READ, WORKSITE_READ, EMPLOYEE_READ | ✓ | ✓ | ✓ | ✓ |
| ORG_UNIT_WRITE, WORKSITE_WRITE, EMPLOYEE_WRITE | ✓ | ✓ | — | — |
| STORAGE_READ | ✓ | ✓ | ✓ | ✓ |
| STORAGE_WRITE | ✓ | ✓ | — | — |

Nguồn khai báo mới: các class `*Permissions` trong module sở hữu.
V5/V6/V9 là dữ liệu tham chiếu legacy.
Role mới không tự có quyền; permission mới cũng không tự thuộc ADMIN.
`scope_type`/`scope_id` chưa được thực thi để lọc đối tượng; có authority
không đồng nghĩa hệ thống đã giới hạn quyền theo tenant/công trình/cá nhân.

Quyền cho settings hiện dùng ORG_UNIT/EMPLOYEE tại `SettingController`;
muốn tách quyền riêng cần thêm khai báo patch, gán role, annotation và test.

## Phụ thuộc Platform

API dùng chung/settings/upgrade thuộc `vn.crewlink.platform`, thay cho các
package shared/setting/upgrade trước đây. Xem [Platform](../platform/README.md).
