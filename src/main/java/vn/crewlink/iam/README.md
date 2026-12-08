# Module: IAM & Bảo Mật (`vn.crewlink.iam`)

## I. Giới Thiệu & Bối Cảnh Nghiệp Vụ
Module **IAM** (Identity & Access Management) chịu trách nhiệm xác thực và phân quyền cho toàn bộ hệ thống CrewLink:
- **Đăng nhập số điện thoại + Argon2id**: Sử dụng số điện thoại định danh trên bảng `users` (tách biệt với contact phone của hồ sơ nhân viên).
- **JWT Authentication**: Access Token (HS256, hạn 15 phút) tự phát hành qua Nimbus; có thể xác thực người dùng bằng OIDC nhưng API vẫn nhận JWT CrewLink.
- **Refresh Token Xoay Vòng (Rotation)**: Refresh Token được lưu trong DB, tự động hủy và cấp mới khi gọi refresh; tự động phát hiện và thu hồi toàn bộ phiên nếu phát hiện tái sử dụng token cũ (*Reuse Guard*).
- **RBAC (Role-Based Access Control)**: Phân quyền theo mã quyền (*Permissions*) qua `@PreAuthorize("hasAuthority('...')")`.

---

## II. Public API & Type Dùng Chung
Các type dưới đây là triển khai nội bộ; modifier `public` chỉ phục vụ truy cập giữa các sub-package của IAM. Module khác không được import chúng:
- `vn.crewlink.iam.internal.user.User`, `UserRepository` (public giữa các sub-package `internal`).
- `vn.crewlink.iam.internal.role.Role`, `Permission`, `RoleAssignment`.

API công khai cho module khác: `vn.crewlink.iam.UserDirectory`.

| Method | Trả về |
|---|---|
| `usersOfEmployees(employeeIds)` | nhân viên → tài khoản ACTIVE |
| `usersWithPermission(tenantId, code)` | tài khoản có permission phạm vi COMPANY |
| `contact(userId)` | phone, email của tài khoản |
| `profiles(userIds)` | `Profile(userId, tenantId, fullName, avatarUrl, active)` cho module chat — không có phone/email vì để hiện cho người khác xem; `tenantId`/`fullName` null khi tài khoản chưa gắn nhân viên; tài khoản bị khoá vẫn trả về với `active = false` |
| `searchActive(tenantId, excludeUserId, query, offset, limit)` | `DirectoryEntry(userId, fullName, avatarUrl, orgUnitName, positionTitle)` cho danh bạ chat — tài khoản ACTIVE đã gắn nhân viên, `tenantId` null thì không lọc công ty; `query` khớp một phần tên, không phân biệt hoa thường/dấu tiếng Việt (`translate()`, không cần `unaccent`); phòng ban/chức danh theo điều động chính đang hiệu lực |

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

Cả hai handler ghi JSON với charset UTF-8 để giữ nguyên thông báo tiếng Việt.
`ProblemDetailEncodingTest` kiểm tra status và nội dung byte của cả 401/403.

### CORS và luồng SSO trên Vercel

Frontend production rewrite `/api/*` về backend nên REST API giữ same-origin
và không cần mở CORS cho trình duyệt. Luồng OAuth được bắt đầu trực tiếp trên
domain backend để redirect URI được tạo đúng host. Profile `vercel` đặt callback
mặc định về `https://crewlink-reactjs.vercel.app/login/sso` và giới hạn origin
WebSocket chat về origin FE; có thể override lần lượt bằng
`SSO_SUCCESS_REDIRECT_URI` và `CREWLINK_CHAT_WS_ALLOWED_ORIGINS`.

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
Role mới không tự có quyền. Permission mới luôn được gán cho `ADMIN` mặc định,
ngoài các role nghiệp vụ khai báo trong `PermissionDefinition`, để admin luôn
nhìn thấy permission và có thể phân quyền tiếp.
`scope_type`/`scope_id` được thực thi cho hồ sơ/điều động nhân viên và danh mục vị trí; xem phạm vi cụ thể bên dưới.

Quyền cho settings hiện dùng ORG_UNIT/EMPLOYEE tại `SettingController`;
muốn tách quyền riêng cần thêm khai báo patch, gán role, annotation và test.

## Phụ thuộc Platform

API dùng chung/settings/upgrade thuộc `vn.crewlink.platform`, thay cho các
package shared/setting/upgrade trước đây. Xem [Platform](../platform/README.md).


## DataScopeService — CO-16

Public API `grants(permission)` trả các `Grant(type, scopeId, employeeId)`
của user đang xác thực, chỉ từ role chứa đúng permission và còn hiệu lực
`[valid_from, valid_to)`. User không ACTIVE hoặc thiếu principal hợp lệ trả
list rỗng. Scope đọc lại DB mỗi lần, nên thu hồi role có hiệu lực với các
endpoint có scope dù JWT cũ chưa hết hạn. `RoleAssignmentRepository` cũng
lọc ngày khi phát JWT mới. Không hợp nhất scope của permission khác.

`requireCompany(permission, tenantId)` dùng cho thao tác quản trị tổ chức.
Các loại scope được Employee giải thành nhân viên qua PostgreSQL:

| Type | scopeId | Ý nghĩa |
|---|---|---|
| SELF | không dùng | employee_id gắn với user |
| ORG_UNIT | org unit UUID | đơn vị và hậu duệ theo cây hiệu lực hôm nay |
| WORK_SITE | work site UUID | nhân viên đang có assignment tại công trình |
| COMPANY | tenant UUID | toàn bộ nhân viên thuộc tenant |
| COMPANY | null | toàn deployment single-tenant, tương thích grant ADMIN/HR cũ |

Không cấp COMPANY null cho người chỉ quản lý một tenant. Type không nhận diện,
ORG_UNIT/WORK_SITE thiếu scopeId, hoặc SELF không có employee_id đều không cấp
quyền xem nhân viên. Quyền ghi danh mục job level chung yêu cầu COMPANY null.

IAM không phụ thuộc Employee/Organization: IAM giải role grant, module sở hữu
nghiệp vụ tự áp scope. Điều này tránh dependency vòng. `@PreAuthorize` vẫn là
lớp kiểm tra permission đầu tiên, không thay thế kiểm tra đối tượng trong service.

Phạm vi đợt này: employee profiles, assignments, positions, ghi tenant/unit/worksite.
API đọc cơ cấu tổ chức, storage và platform settings vẫn dùng policy hiện có;
không được suy diễn rằng mọi API đã trở thành multi-tenant isolation hoàn chỉnh.
`CoreIssuesIntegrationTest` kiểm tra COMPANY/ORG_UNIT/WORK_SITE/SELF, hậu duệ,
role bị thu hồi/chưa hiệu lực, assignment hết hạn/tương lai, scope khác permission
và ghi ngoài scope. Chạy `./mvnw clean verify` kèm `ModularityTests`.

## CO-17 — SSO OIDC và xác thực hai lớp TOTP

`V22__add_sso_and_mfa.sql` tạo `external_identities` (duy nhất theo
issuer/subject), `sso_exchange_codes` (mã băm, dùng một lần, 60 giây),
`mfa_credentials` (bí mật AES-GCM gắn với user, thời hạn thiết lập, bước TOTP
cuối cùng) và `mfa_challenges` (mã băm, dùng một lần, 5 phút, tối đa 5 lần
sai). Các entity kế thừa `BaseEntity`. Không có tài khoản SSO tự động tạo:
ADMIN có `IAM_SSO_LINK` với grant COMPANY toàn hệ thống phải liên kết trước
issuer, subject và user ID. Điều này ngăn ánh xạ theo email dễ bị giả mạo.

| Method | Path | Quyền | Hành vi |
|---|---|---|---|
| POST | `/api/auth/login` | Public | Token pair 200 hoặc MFA challenge 202. |
| POST | `/api/auth/2fa/verify` | Public | Challenge + TOTP, cấp token pair. |
| GET | `/api/auth/2fa/status` | Authenticated | Trạng thái bật/tắt. |
| POST | `/api/auth/2fa/setup` | Authenticated | Xác nhận password, trả secret và otpauth URI trong 10 phút. |
| POST | `/api/auth/2fa/confirm` | Authenticated | TOTP đầu tiên, bật MFA, thu hồi refresh token cũ. |
| POST | `/api/auth/2fa/disable` | Authenticated | Password + TOTP mới, tắt MFA, thu hồi refresh token cũ. |
| GET | `/api/auth/sso/config` | Public | Báo SSO được cấu hình và URL bắt đầu. |
| POST | `/api/auth/sso/exchange` | Public | Mã một lần từ OIDC callback thành token pair hoặc MFA challenge. |
| POST | `/api/auth/sso/links` | `IAM_SSO_LINK` + COMPANY toàn hệ thống | Liên kết issuer/subject/userId. |

TOTP dùng HMAC-SHA1, chu kỳ 30 giây, 6 chữ số, cửa sổ ±1 và chặn dùng lại
bước đã chấp nhận. Bí mật MFA mã hóa bằng `CREWLINK_MFA_ENCRYPTION_KEY`
(Base64 của khóa AES 256-bit); cần giữ ổn định qua các lần deploy. Khi chưa
có khóa, setup MFA báo lỗi cấu hình, còn đăng nhập thường vẫn hoạt động.
Không ghi bí mật hoặc mã TOTP vào log. Thao tác bật/tắt thu hồi refresh token
hiện có; access JWT đã phát vẫn sống đến hết TTL 15 phút. Cần HTTPS ở môi
trường thực để bảo vệ password, mã TOTP và token.

Để bật OIDC, cấu hình Spring OAuth2 client registration tên `crewlink` với
`client-id`, `client-secret`, `scope: openid` và provider `issuer-uri` của
Identity Provider. Callback cần đăng ký là
`https://<backend-host>/login/oauth2/code/crewlink`. Đặt
`SSO_SUCCESS_REDIRECT_URI=https://<frontend-host>/login/sso`; callback chỉ
cho HTTPS hoặc HTTP localhost. OIDC filter chain giữ session tạm cho vòng
redirect; REST API còn lại dùng JWT. Frontend nhận exchange code qua URL
fragment và xóa fragment trước khi đổi token. SSO chưa được bật nếu thiếu
client registration. Không có provider cụ thể được hardcode.

`MfaTotpTest` kiểm tra vector RFC 6238 và replay; `MfaSsoIntegrationTest`
kiểm tra setup/confirm/challenge/disable, 401, OTP sai, SSO link và mã dùng
một lần qua PostgreSQL với JWT thật. Test không kết nối IdP bên ngoài; thử
vòng OIDC redirect thực tế cần cấu hình IdP tại môi trường tích hợp.

## Quản trị IAM

Các endpoint `/api/iam/admin/**` cho phép quản trị viên có quyền
`IAM_ADMIN` xem và tạo user, bật/tắt trạng thái tài khoản, xem role và
permission, cũng như cấp/thu hồi role assignment theo scope `COMPANY`,
`ORG_UNIT`, `WORK_SITE` hoặc `SELF`. Endpoint `/api/iam/admin/scopes` trả về
các grant hiện tại để frontend quyết định phạm vi dữ liệu của người dùng.
Mật khẩu luôn được mã hóa qua `PasswordEncoder`; API không bao giờ trả về
password hash. Assignment có `validFrom`/`validTo` để giữ lịch sử thay đổi
quyền theo thời gian.

Quản trị viên có thể liên kết hoặc đổi hồ sơ nhân viên của tài khoản bằng
`PUT /api/iam/admin/users/{id}/employee` với body `{ "employeeId": "<uuid>" }`;
API chỉ trả `userId` và `employeeId`, không trả thông tin tài khoản khác.
Nhân viên không tồn tại trả 404, hồ sơ đã liên kết với tài khoản khác trả 409.
`DELETE /api/iam/admin/users/{id}/employee` xóa liên kết, không xóa tài khoản
hay hồ sơ. Cả hai endpoint yêu cầu `IAM_ADMIN`. V66 thêm unique partial index
`uq_users_employee_id` để giữ invariant một tài khoản cho mỗi nhân viên ở DB
(các tài khoản chưa liên kết vẫn được phép); nếu dữ liệu hiện có có liên kết
trùng lặp, cần xử lý trước khi migration chạy. Không thêm audit riêng vì các
luồng quản trị IAM hiện tại chưa dùng `AuditTrail`.

## Scope theo cây tổ chức cho chấm công, nghỉ phép, lương (issue #85)

`DataScopeService.canAccess(permission, tenantId, employeeId, from, to)` (một nhân viên) và `visible(permission, tenantId, from, to)`
(lọc danh sách; `Visible.contains`) hợp các grant của permission: COMPANY (tenant hoặc null) → tất cả; SELF → `employee_id` của tài khoản;
**ORG_UNIT → các nhân viên trong cây con người đó quản lý trong đúng khoảng ngày**, lấy từ cổng `ManagedEmployees` (cài đặt ở `graph.internal`
bằng `ScopeQuery`, gồm người điều chuyển tạm trong đúng khoảng điều động, loại người đã chuyển đi). Người quản lý được xác định bằng
`employee_id` của tài khoản (cạnh `MANAGES` trong đồ thị); `scope_id` của grant ORG_UNIT hiện không thu hẹp thêm. Khoảng ngày dài hơn 366 ngày được tách thành nhiều lần hỏi.
COMPANY/SELF trả lời ngay từ PostgreSQL, **chỉ grant ORG_UNIT mới truy vấn cây tổ chức**.

| Module | Endpoint đã lọc theo scope | Giữ nguyên COMPANY |
|---|---|---|
| attendance | `GET /punches`, `/schedules`, `/daily` (một nhân viên); `GET /anomalies`, `/explanations`, `/month-closures/{y}/{m}/lines` (lọc danh sách) | cấu hình ca, chốt tháng, nhập/sửa log, `GET /shifts`; bảng công đơn vị (`TimesheetReviewService`) vẫn theo trưởng đơn vị/HR của chính module (đã theo cây tổ chức, không đặt thêm bộ lọc thứ hai) |
| leave | `GET /employees/{id}/requests`, `/balance` | — |
| payroll | `GET /runs/{id}/payslips` (lọc), `/runs/{id}/payslips/{employeeId}`, `/employees/{id}/payslips` | danh sách/tổng kỳ lương, báo cáo chi phí/BHXH, file chuyển khoản (số liệu tổng hợp toàn công ty) |
| salary | `GET /current` (lọc), `GET /employees/{id}/history` (theo ngày hôm nay) | ghi lương |

Hiệu năng: lọc là `Set.contains` trong bộ nhớ trên danh sách đã đọc; chi phí thêm duy nhất là một lần hỏi `ScopeQuery` mỗi request của người quản lý
(cache Redis 10 giây theo tenant/quản lý/khoảng ngày, xem README `graph`), không phụ thuộc số dòng. Số đo (`ManagerScopeIntegrationTest.largeListStaysFast`, `/anomalies` 4.000 dòng, khoảng 2.000 ngày tức 6 lần hỏi đồ thị, cache nguội/ấm): COMPANY ≈ 100–160 ms, ORG_UNIT ≈ 145–170 ms trên máy dev — chênh lệch nằm trong nhiễu.
