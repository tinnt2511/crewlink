# Module: Employee (`vn.crewlink.employee`)

## I. Giới Thiệu & Bối Cảnh Nghiệp Vụ
Module **Employee** quản lý toàn bộ vòng đời và quá trình công tác của nhân sự trong doanh nghiệp:
- **Hồ sơ nhân sự (Profile)**: Mã nhân viên, họ tên, ngày sinh, CCCD, thông tin liên lạc (phone/email), ngày tuyển dụng, trạng thái (`ACTIVE`, `INACTIVE`).
- **Chức danh & Định biên (Positions & Job Levels)**: Chức danh công việc theo phòng ban, số lượng định biên (*headcount*) và cấp bậc chuyên môn (*rank*).
- **Quá trình công tác & Điều động (Assignments)**: Quản lý bổ nhiệm phòng ban, công trình và tuyến báo cáo quản trị trực tiếp theo cơ chế **Effective Dating**. Mỗi nhân sự chỉ có 1 assignment chính thức tại một thời điểm, không chồng lấn.

---

## II. Public API & Domain Events

### 1. Domain Events:
- **`EmployeeAssignmentChanged`** (Record):
  ```java
  public record EmployeeAssignmentChanged(
      UUID assignmentId,
      UUID tenantId,
      UUID employeeId,
      UUID orgUnitId,
      UUID positionId,
      UUID workSiteId,
      UUID managerId,
      String assignmentType,
      LocalDate effectiveFrom,
      LocalDate effectiveTo,
      Instant occurredAt
  )
  ```
  *Ý nghĩa*: Được phát ra mỗi khi có sự kiện điều động, chuyển phòng ban, bổ nhiệm hoặc đổi người quản lý trực tiếp.

---

## III. Chi Tiết Triển Khai Nội Bộ (`*.internal`)

### 1. Cấu Trúc Sub-packages:
- `vn.crewlink.employee.internal.profile`: Quản lý hồ sơ nhân viên (`Employee`, `EmployeeRepository`, `EmployeeService`, `EmployeeController`).
- `vn.crewlink.employee.internal.position`: Vị trí & Cấp bậc (`Position`, `JobLevel`, `PositionService`, `PositionController`).
- `vn.crewlink.employee.internal.assignment`: Điều động công tác (`EmployeeAssignment`, `EmployeeAssignmentService`, `EmployeeAssignmentController`).

### 2. Database Schema & Tables:
- **`employees`** (`V2__create_employee_schema.sql`):
  - `id` (UUIDv7), `tenant_id` (FK tenants), `code` (VARCHAR 50), `full_name`, `birth_date`, `national_id_enc`, `phone`, `email`, `hired_at`, `status`.
  - Ràng buộc: `UNIQUE (tenant_id, code)`.
- **`job_levels`** (`V2__create_employee_schema.sql`): `code` (UNIQUE), `name`, `rank`.
- **`positions`** (`V2__create_employee_schema.sql`): `org_unit_id` (FK org_units), `job_level_id` (FK job_levels), `title`, `headcount`.
- **`employee_assignments`** (`V2__create_employee_schema.sql`):
  - `employee_id` (FK), `org_unit_id` (FK), `position_id` (FK), `work_site_id` (FK), `manager_id` (FK employees), `assignment_type` (`PRIMARY` / `TEMPORARY_TRANSFER`), `effective_from`, `effective_to`, `reason`.
  - `V65__add_assignment_cancellation_audit.sql` bổ sung `status` (`ACTIVE` / `CANCELED`), `canceled_at`, `canceled_by`, `cancellation_reason`; ràng buộc `EXCLUDE USING gist` chỉ chặn chồng lấn giữa các dòng `ACTIVE`. Dòng đã hủy không bị xóa và luôn còn trong history.
  - Các thao tác sửa/hủy ghi `audit_entries` cùng transaction qua `AuditTrail`; nhật ký lưu actor và các tên trường thay đổi, không lưu giá trị nhạy cảm.

### 3. REST API Endpoints:

| Method | Path | Quyền Yêu Cầu | Mô Tả |
|---|---|---|---|
| `GET` | `/api/employees` | `EMPLOYEE_READ` | Danh sách/tìm kiếm nhân viên (`?tenantId=&keyword=&status=`) |
| `GET` | `/api/employees/{id}` | `EMPLOYEE_READ` | Chi tiết hồ sơ nhân viên |
| `POST` | `/api/employees` | `EMPLOYEE_WRITE` | Tạo mới hồ sơ nhân viên |
| `PUT` | `/api/employees/{id}` | `EMPLOYEE_WRITE` | Cập nhật hồ sơ nhân viên |
| `POST` | `/api/employees/{id}/assignments` | `EMPLOYEE_ASSIGNMENT_WRITE` | Điều động nhân viên (phòng ban, vị trí, công trình, quản lý) |
| `PUT` | `/api/employees/{id}/assignments/{assignmentId}` | `EMPLOYEE_ASSIGNMENT_WRITE` | Sửa thông tin lệnh; không cho đổi `effectiveFrom` |
| `POST` | `/api/employees/{id}/assignments/{assignmentId}/cancel` | `EMPLOYEE_ASSIGNMENT_WRITE` | Hủy có lý do, lưu metadata và khôi phục khoảng của lệnh liền trước nếu có |
| `GET` | `/api/employees/{id}/assignments?from=&to=` | `EMPLOYEE_ASSIGNMENT_READ` | History gồm cả lệnh đã hủy và metadata hủy |
| `GET` | `/api/employees/positions` | `EMPLOYEE_READ` | Danh sách chức danh theo đơn vị (`?orgUnitId=`) |
| `GET` | `/api/employees/positions/job-levels` | `EMPLOYEE_READ` | Danh mục cấp bậc chức danh |
| `POST` | `/api/employees/positions` | `EMPLOYEE_WRITE` | Tạo chức danh công việc mới |

---

## IV. Phân Quyền & Bảo Mật

- `EMPLOYEE_READ`: ADMIN, HR, MANAGER, EMPLOYEE
- `EMPLOYEE_WRITE`: ADMIN, HR
- `EMPLOYEE_ASSIGNMENT_READ`: ADMIN, HR, MANAGER, EMPLOYEE
- `EMPLOYEE_ASSIGNMENT_WRITE`: ADMIN, HR, MANAGER

---

## V. Tích Hợp Đồ Thị (Neo4j Integration)

Sự kiện `EmployeeAssignmentChanged` được xử lý bởi `EmployeeAssignmentProjector` trong module `graph`:
- `MERGE (e:Employee)-[r:ASSIGNED_TO]->(o:OrgUnit)`
- `MERGE (e)-[r:WORKS_AT]->(w:WorkSite)`
- `MERGE (e)-[r:REPORTS_TO]->(m:Employee)`

---

## VI. Hướng Dẫn Kiểm Thử

- **Integration Test**: `vn.crewlink.employee.EmployeeAssignmentIntegrationTest`
- Lệnh chạy test:
  ```bash
  export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
  ./mvnw test -Dtest=EmployeeAssignmentIntegrationTest
  ```

## Khai báo permissions/settings của module

`EmployeePermissions`, `EmployeeSettings` là các class khai báo thuộc module này. Thêm định nghĩa
vào danh sách trả về của patch rồi chạy `./crew upgrade` để đồng bộ DB.
Xem [hướng dẫn và chính sách upgrade](../platform/upgrade.md).

## Phụ thuộc Platform

API dùng chung/settings/upgrade thuộc `vn.crewlink.platform`, thay cho các
package shared/setting/upgrade trước đây. Xem [Platform](../platform/README.md).


## Core issues #5, #10, #11, #16 — hồ sơ, danh mục và phạm vi dữ liệu

### Hồ sơ và CCCD

`POST /api/employees` và `PUT /api/employees/{id}` nhận thêm `address`
(tối đa 500 ký tự), `nationalId` (9 hoặc 12 chữ số; chuỗi rỗng để xóa).
Khi cập nhật, bỏ `nationalId` hoặc gửi null giữ nguyên CCCD đã lưu. Các trường
hồ sơ còn lại theo ngữ nghĩa PUT: trường tùy chọn bị bỏ sẽ trở thành null.
Email, ngày sinh không ở tương lai và status `ACTIVE|INACTIVE|TERMINATED`
được kiểm tra tại DTO. GET chi tiết và phản hồi ghi trả CCCD sau giải mã;
GET danh sách luôn trả `nationalId: null`.

- V13 thêm `employees.address`; `national_id_enc` có từ V2, chỉ lưu ciphertext.
- `NationalIdCipher` dùng AES-256-GCM, nonce ngẫu nhiên 12 byte, authentication
  tag 128 bit, AAD là employee UUID; định dạng `v1:<Base64(nonce+ciphertext+tag)>`.
- Cấu hình `CREWLINK_EMPLOYEE_NATIONAL_ID_KEY` là khóa ngẫu nhiên 32 byte,
  Base64. Có thể tạo bằng `openssl rand -base64 32`; lưu trong secret manager,
  không commit khóa vào repo. Thiếu khóa: các hồ sơ không có CCCD vẫn hoạt động;
  ghi/giải mã CCCD thất bại và transaction rollback, không lưu plaintext.
- Giữ khóa cùng bản sao lưu DB. Đổi khóa cần một quy trình giải mã bằng khóa cũ
  và mã hóa lại bằng khóa mới; thay biến môi trường đơn thuần không xoay khóa dữ liệu.
  Dữ liệu legacy không mang prefix `v1:` cần chuyển đổi riêng, không tự coi là plaintext.
- Mapper hồ sơ dùng MapStruct; không serialize JPA entity hoặc ciphertext.

### Cấp bậc, vị trí và định biên

Danh mục `job_levels(code, name, rank)` biểu diễn cấp/ngạch và thứ tự bậc.
Mã cấp bậc ổn định, không đổi qua PUT. Danh mục này dùng chung deployment;
chỉ `EMPLOYEE_WRITE` với `COMPANY` scope_id null được ghi danh mục chung.
Vị trí độc lập với nhân viên, gắn cố định một org unit; không đổi orgUnitId qua PUT.
Cấp bậc/title/headcount có thể cập nhật. Headcount phải >= 1.

| Method | Path | Quyền | DTO / kết quả |
|---|---|---|---|
| GET, POST | `/api/employees/positions` | EMPLOYEE_READ / EMPLOYEE_WRITE | POST: orgUnitId, jobLevelId, title, headcount (mặc định 1); GET lọc orgUnitId tùy chọn |
| GET, PUT, DELETE | `/api/employees/positions/{id}` | EMPLOYEE_READ / EMPLOYEE_WRITE | PUT: jobLevelId, title, headcount |
| GET | `/api/employees/positions/{id}/staffing?atDate=YYYY-MM-DD` | EMPLOYEE_READ | positionId, atDate, headcount, occupied, vacant, overstaffed |
| GET | `/api/employees/positions/staffing?orgUnitId=&atDate=` | EMPLOYEE_READ | danh sách như trên cho mọi vị trí đọc được (lọc theo đơn vị nếu có) |
| GET, POST | `/api/employees/positions/job-levels` | EMPLOYEE_READ / EMPLOYEE_WRITE | POST: code, name, rank >= 0 |
| PUT, DELETE | `/api/employees/positions/job-levels/{id}` | EMPLOYEE_WRITE | PUT: code hiện tại, name, rank |

DELETE chỉ thành công khi không còn FK tham chiếu; kể cả assignment lịch sử
vẫn chặn xóa vị trí (409), bảo toàn lịch sử công tác. Không cascade xóa.

Staffing đếm nhân viên có assignment hiệu lực `[effective_from, effective_to)`
tại `atDate` (mặc định hôm nay). `headcount` là **định biên hiện được cấu hình**;
`atDate` chọn mốc số người giữ vị trí, không khôi phục lịch sử cấu hình headcount.
`vacant=max(headcount-occupied,0)`, `overstaffed=max(occupied-headcount,0)`.
Vượt định biên được biểu diễn trong kết quả để cảnh báo; không tự chặn điều động
hoặc gửi notification. Các thao tác danh mục không phát event đồ thị mới.

### Scope và điều động

`internal.access.EmployeeAccess` dùng `iam.DataScopeService` và API công khai
`organization.OrganizationQuery`, không import internal của module khác.

- List/get dùng scope của EMPLOYEE_READ; update dùng EMPLOYEE_WRITE.
- Tạo hồ sơ chưa có assignment cần COMPANY phù hợp tenant.
- SELF: employeeId gắn với user; ORG_UNIT: đơn vị và hậu duệ theo cây hiện tại;
  WORK_SITE: assignment công trình hiện tại; COMPANY: tenantId hoặc toàn deployment
  khi scopeId null theo quy ước single-tenant cũ.
- Scope của role không mang permission đang kiểm tra không được dùng mở rộng quyền.
- Role và assignment hết hạn đúng ngày `valid_to`/`effective_to` không còn hiệu lực.
- Ngoài scope trả 403; danh sách chỉ trả bản ghi trong scope. ID không tồn tại trả
  404 khi người gọi có COMPANY toàn deployment; người bị giới hạn scope có thể nhận
  403 để không tiết lộ sự tồn tại hồ sơ.
- Điều động cần EMPLOYEE_ASSIGNMENT_WRITE trên nhân viên hiện tại và nơi đến;
  đơn vị/công trình phải cùng tenant với nhân viên, vị trí phải thuộc đơn vị đến.
  Luồng đóng/mở effective dating và EmployeeAssignmentChanged → Neo4j giữ nguyên.
- List/get/update/delete vị trí yêu cầu scope COMPANY hoặc ORG_UNIT phù hợp.
  Scope SELF/WORK_SITE không mở quyền quản lý toàn bộ danh mục vị trí của phòng ban.

Kiểm thử: `CoreIssuesIntegrationTest`, `NationalIdCipherTest`,
`EmployeeProfileIntegrationTest`, `EmployeeAssignmentIntegrationTest`.
Chạy `JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home ./mvnw clean verify`
để kiểm tra cả JWT thật, DB, domain event/Neo4j và ranh giới module.

## CO-06 — Người phụ thuộc

Hồ sơ người phụ thuộc thuộc một nhân viên (`employeeId`) và phục vụ lưu dữ liệu
đăng ký giảm trừ gia cảnh. Chức năng này không tự xác định điều kiện được giảm
trừ hay tính tiền thuế. Quan hệ có các giá trị `CHILD`, `SPOUSE`, `PARENT`,
`OTHER` (con, vợ/chồng, cha/mẹ, quan hệ khác); tên, ngày sinh, ngày bắt đầu
đăng ký là bắt buộc. Số giấy tờ định danh và mã số thuế người phụ thuộc là
tùy chọn. `deductionTo` để trống nghĩa là chưa kết thúc; khoảng đăng ký được
xem theo quy ước `[deductionFrom, deductionTo)` nên ngày kết thúc không còn
nằm trong khoảng. Ngày kết thúc phải sau ngày bắt đầu; ràng buộc được kiểm
tra tại service và DB. Không áp quy tắc hợp lệ thuế theo tuổi/quan hệ vì
issue không định nghĩa chính sách đó.

Migration `V15__create_dependents.sql` tạo `employee_dependents`, FK tới
`employees`, hai cột ciphertext (`identity_number_enc`, `tax_code_enc`),
`deduction_from`, `deduction_to`, `archived_at` và timestamp theo `BaseEntity`.
`DELETE` đặt `archived_at`, giữ bản ghi trong PostgreSQL để đối soát nhưng loại
khỏi API; không cascade sang nhân viên. Không có domain event hoặc projection
Neo4j: dữ liệu thuế chỉ nằm ở PostgreSQL.

| Method | Path | Quyền | Ý nghĩa |
|---|---|---|---|
| GET | `/api/employees/{employeeId}/dependents?atDate=YYYY-MM-DD` | `EMPLOYEE_READ` và scope của nhân viên | Danh sách chưa hủy; `atDate` tùy chọn lọc theo khoảng đăng ký. Số giấy tờ/mã số thuế luôn `null` trong list. |
| GET | `/api/employees/{employeeId}/dependents/{id}` | `EMPLOYEE_READ` và scope của nhân viên | Chi tiết, giải mã số giấy tờ và mã số thuế. |
| POST | `/api/employees/{employeeId}/dependents` | `EMPLOYEE_WRITE` và scope của nhân viên | Tạo hồ sơ; trả 201. |
| PUT | `/api/employees/{employeeId}/dependents/{id}` | `EMPLOYEE_WRITE` và scope của nhân viên | Sửa toàn bộ thông tin thường. `identityNumber`/`taxCode` null hoặc bỏ qua giữ giá trị cũ; chuỗi rỗng xóa. |
| DELETE | `/api/employees/{employeeId}/dependents/{id}` | `EMPLOYEE_WRITE` và scope của nhân viên | Hủy đăng ký, trả 204. |

`DependentRequest`: `fullName` (tối đa 255), `relationship`, `birthDate`
(không ở tương lai), `identityNumber` (tối đa 30), `taxCode` (tối đa 20),
`deductionFrom`, `deductionTo`. `DependentResponse` thêm `id`, `employeeId`,
`createdAt`, `updatedAt`; chi tiết/ghi có thể trả hai trường nhạy cảm đã giải
mã. Không serialize JPA entity; `DependentMapper` dùng MapStruct.

Hai giá trị nhạy cảm dùng `NationalIdCipher` AES-256-GCM với nonce ngẫu nhiên
và AAD là UUID của chính bản ghi người phụ thuộc. Cần giữ
`CREWLINK_EMPLOYEE_NATIONAL_ID_KEY` theo hướng dẫn ở trên để đọc lại dữ liệu;
không ghi plaintext vào PostgreSQL. Endpoint kiểm tra JWT và permission trước,
sau đó `EmployeeAccess` kiểm tra scope. Thiếu token trả 401; thiếu permission
hoặc ngoài scope trả 403; nhân viên/người phụ thuộc không có trả 404; dữ liệu
sai trả 400.

`DependentIntegrationTest` dùng JWT thật và Testcontainers để kiểm tra tạo,
xem, sửa, hủy, mã hóa trong PostgreSQL, biên ngày, lỗi 400/401/403/404.
Không có event mới nên không cần kiểm tra projector Neo4j cho người phụ thuộc;
`./mvnw clean verify` vẫn chạy các test projector và `ModularityTests` của repo.

## CO-07 — Tài khoản ngân hàng phục vụ chi lương

Một nhân viên có thể lưu nhiều tài khoản ngân hàng, tối đa **một tài khoản
chính còn hiệu lực**. Tài khoản đầu tiên tự động là tài khoản chính. Khi chọn
tài khoản khác làm chính, service hạ cờ tài khoản cũ bằng `saveAndFlush` trước
khi nâng cờ tài khoản mới; partial unique index ở PostgreSQL ngăn hai tài
khoản chính cùng tồn tại. Không được hủy tài khoản chính khi còn tài khoản
khác: phải chỉ định tài khoản nhận lương mới trước (409). Nếu chỉ còn một
tài khoản, có thể hủy và nhân viên sẽ chưa có tài khoản chi lương. Hủy đặt
`archived_at`, giữ dữ liệu để đối soát và loại khỏi API; không tự chuyển tiền
hay tạo kỳ lương.

Migration `V16__create_bank_accounts.sql` tạo `employee_bank_accounts`: FK
`employee_id`, `bank_name`, `bank_code`, `branch_name`, `account_holder_name`,
`account_number_enc`, `account_number_last4`, `encryption_id`, `is_primary`, `archived_at`,
`created_at`, `updated_at`, partial unique index cho `(employee_id)` khi
`is_primary AND archived_at IS NULL`. `EmployeeBankAccount` extend `BaseEntity`.
Số tài khoản lưu dạng chuỗi để giữ số 0 ở đầu; chấp nhận 4–34 ký tự chữ/số.
Tên ngân hàng và chủ tài khoản bắt buộc; mã ngân hàng/chi nhánh tùy chọn.
Không kiểm tra danh mục ngân hàng hoặc tên chủ tài khoản với ngân hàng ngoài.

Số tài khoản được mã hóa AES-256-GCM bằng `NationalIdCipher`, AAD là UUID `encryption_id` sinh riêng cho
chính bản ghi trước lần lưu đầu tiên. Khóa triển khai
`CREWLINK_EMPLOYEE_NATIONAL_ID_KEY` phải được giữ ổn định như với CCCD và
người phụ thuộc. Danh sách **không giải mã**, chỉ trả `••••` cộng bốn ký tự
cuối được lưu riêng. GET chi tiết giải mã số đầy đủ khi được gọi. Payload
không bao gồm ciphertext; MapStruct dựng `BankAccountResponse`.

| Method | Path | Quyền | Hành vi |
|---|---|---|---|
| GET | `/api/employees/{employeeId}/bank-accounts` | `EMPLOYEE_BANK_ACCOUNT_READ` + scope nhân viên | Danh sách tài khoản chưa hủy; số đã che. |
| GET | `/api/employees/{employeeId}/bank-accounts/{id}` | `EMPLOYEE_BANK_ACCOUNT_READ` + scope nhân viên | Chi tiết gồm số đầy đủ. |
| POST | `/api/employees/{employeeId}/bank-accounts` | `EMPLOYEE_BANK_ACCOUNT_WRITE` + scope nhân viên | Tạo; `primary` tùy chọn, tài khoản đầu tự là chính; trả 201. |
| PUT | `/api/employees/{employeeId}/bank-accounts/{id}` | `EMPLOYEE_BANK_ACCOUNT_WRITE` + scope nhân viên | Sửa thông tin; `accountNumber` null/bỏ qua giữ số cũ. |
| PUT | `/api/employees/{employeeId}/bank-accounts/{id}/primary` | `EMPLOYEE_BANK_ACCOUNT_WRITE` + scope nhân viên | Chọn tài khoản chi lương chính; gọi lại an toàn. |
| DELETE | `/api/employees/{employeeId}/bank-accounts/{id}` | `EMPLOYEE_BANK_ACCOUNT_WRITE` + scope nhân viên | Hủy mềm; trả 204. |

Quyền mới khai báo qua `EmployeePermissions`: `EMPLOYEE_BANK_ACCOUNT_READ`
và `EMPLOYEE_BANK_ACCOUNT_WRITE`, mặc định dành cho ADMIN và HR. Sau khi
nâng cấp ứng dụng cần chạy `./crew upgrade` để đồng bộ quyền vào DB; không
sửa migration IAM đã chạy. Quyền ngân hàng độc lập với `EMPLOYEE_READ/WRITE`:
người có quyền hồ sơ thông thường không tự xem được số tài khoản. Service
kiểm tra thêm `EmployeeAccess` theo scope nhân viên. Thiếu JWT trả 401,
thiếu permission hoặc ngoài scope trả 403, ID không có trả 404, đầu vào sai
trả 400, cố hủy tài khoản chính khi còn tài khoản khác trả 409 qua
`GlobalExceptionHandler`.

`BankAccountIntegrationTest` dùng JWT thật, PostgreSQL Testcontainers kiểm
tra mã hóa, số che, tài khoản chính duy nhất, đổi tài khoản chính, hủy mềm,
quyền/scope và lỗi 400/401/403/404/409. Không có event hay projection Neo4j
cho tài khoản ngân hàng; `./mvnw clean verify` vẫn chạy toàn bộ test
projector và `ModularityTests` của repo.

Cờ `primary` và thông tin tài khoản là **trạng thái hiện tại**, không phải lịch
sử phiên bản của lựa chọn nhận lương. Bảng này không thay thế chứng từ/kết quả
chuyển khoản: module chi lương về sau phải chụp tài khoản đã sử dụng vào bản
ghi kỳ lương/giao dịch tại thời điểm chi để đối soát chính xác khi hồ sơ này
được sửa. Bản ghi hủy vẫn tồn tại, nhưng các lần sửa trường trên cùng bản ghi
không được version hóa.

## CO-08 — Liên hệ khẩn cấp

Nhân viên có thể có nhiều người liên hệ khi xảy ra sự cố. Một liên hệ đang
hoạt động là **chính** để nhân sự biết nên gọi ai trước. Liên hệ đầu tiên tự
được chọn; khi chọn người khác, service hạ cờ cũ và flush trước khi đặt cờ
mới. PostgreSQL bảo vệ invariant tối đa một liên hệ chính bằng partial unique
index. Không được hủy liên hệ chính khi còn liên hệ khác (409): cần chọn người
mới trước. Hủy là soft archive để giữ dấu vết chỉnh sửa; bản ghi đã hủy không
có trong API. `primary` là trạng thái hiện tại, không phải lịch sử sự cố.

Migration `V17__create_emergency_contacts.sql` tạo bảng
`employee_emergency_contacts`: `id` UUIDv7, `employee_id` FK, `full_name`,
`relationship`, `phone`, `alternate_phone`, `notes`, `is_primary`,
`archived_at`, `created_at`, `updated_at`; index active employee và unique
active primary. Entity `EmergencyContact` extend `BaseEntity`. Họ tên, quan
hệ và số chính bắt buộc; số phụ, ghi chú tùy chọn. Số điện thoại được lưu như
chuỗi liên hệ trong PostgreSQL, không mã hóa; dữ liệu này chỉ cấp qua quyền
riêng và **không** nằm trong projection Social.

| Method | Path | Quyền | Hành vi |
|---|---|---|---|
| GET | `/api/employees/{employeeId}/emergency-contacts` | `EMPLOYEE_EMERGENCY_CONTACT_READ` + scope | Liệt kê liên hệ còn hiệu lực. |
| GET | `/api/employees/{employeeId}/emergency-contacts/{id}` | `EMPLOYEE_EMERGENCY_CONTACT_READ` + scope | Xem chi tiết. |
| POST | `/api/employees/{employeeId}/emergency-contacts` | `EMPLOYEE_EMERGENCY_CONTACT_WRITE` + scope | Tạo, trả 201; `primary` tùy chọn. |
| PUT | `/api/employees/{employeeId}/emergency-contacts/{id}` | `EMPLOYEE_EMERGENCY_CONTACT_WRITE` + scope | Cập nhật tên, quan hệ, số, ghi chú; đổi primary qua endpoint riêng. |
| PUT | `/api/employees/{employeeId}/emergency-contacts/{id}/primary` | `EMPLOYEE_EMERGENCY_CONTACT_WRITE` + scope | Chọn liên hệ chính; gọi lại an toàn. |
| DELETE | `/api/employees/{employeeId}/emergency-contacts/{id}` | `EMPLOYEE_EMERGENCY_CONTACT_WRITE` + scope | Hủy mềm, trả 204. |

Quyền READ mặc định cho ADMIN, HR, MANAGER; WRITE cho ADMIN, HR. Chạy
`./crew upgrade` ở DB hiện có để đồng bộ quyền. JWT thiếu trả 401, thiếu
quyền/ngoài scope trả 403, ID không có hoặc đã hủy trả 404, dữ liệu không hợp
lệ trả 400. `EmergencySocialIntegrationTest` kiểm tra CRUD, duy nhất primary,
soft archive và các lỗi qua JWT thật + PostgreSQL Testcontainers. Không phát
domain event vì chưa có read model đồ thị cho liên hệ khẩn cấp; toàn bộ test
projector Neo4j hiện có vẫn chạy trong `./mvnw clean verify`.

## CO-09 — Hồ sơ công khai cho Social

`SocialEmployeeProfile` và `SocialEmployeeQuery` nằm tại **root package**
`vn.crewlink.employee`, là public API Java để module Social tương lai đọc.
Projection allowlist chỉ gồm UUID, họ tên, URL ảnh đại diện và ba trường có
thể được cho phép riêng: số điện thoại, email, ngày sinh. Không đưa entity
`Employee`, DTO HR hay các cột CCCD, địa chỉ, tài khoản ngân hàng, người phụ
thuộc, liên hệ khẩn cấp qua API liên module. Query SQL dùng `CASE WHEN` để
chỉ chọn giá trị đã bật; JSON bỏ hẳn khóa của trường đang ẩn.

Migration `V18__add_social_visibility.sql` thêm ba cờ boolean
`social_phone_visible`, `social_email_visible`, `social_birth_date_visible`
trên `employees`, đều mặc định **false** cho hồ sơ hiện có và hồ sơ mới. Họ
tên/ảnh là thông tin cơ bản; HR có `EMPLOYEE_WRITE` và scope mới được chỉnh
ba cờ. Thay đổi cờ có hiệu lực ngay với lần đọc kế tiếp; không có event mới
vì Social chưa có projector/read model. Nếu tạo cache Social sau này, cần
thiết kế invalidation theo thay đổi visibility trước khi dùng cache.

| Method | Path | Quyền | DTO |
|---|---|---|---|
| GET | `/api/employees/{id}/social-profile` | `EMPLOYEE_SOCIAL_READ` + scope | `SocialEmployeeProfile`, chỉ trường được phép. |
| GET | `/api/employees/{id}/social-visibility` | `EMPLOYEE_WRITE` + scope | Ba cờ trong `SocialVisibilityResponse`. |
| PUT | `/api/employees/{id}/social-visibility` | `EMPLOYEE_WRITE` + scope | Ba Boolean bắt buộc trong `SocialVisibilityRequest`. |

`EMPLOYEE_SOCIAL_READ` mặc định cho ADMIN, HR, MANAGER, EMPLOYEE qua
`EmployeePermissions`; chạy `./crew upgrade` để đồng bộ. Endpoint Social
vẫn yêu cầu JWT và scope nhân viên, không phải endpoint anonymous. Thiếu
token trả 401, thiếu quyền/scope trả 403, ID không có trả 404, request thiếu
cờ trả 400. `EmergencySocialIntegrationTest` xác nhận mặc định ẩn, bật/tắt
hiển thị, không rò trường private, quyền và các kịch bản lỗi. Chạy
`JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home ./mvnw clean verify`
để kiểm tra cả `ModularityTests` và Testcontainers.
# Nhật ký thay đổi hồ sơ — CO-27

`EmployeeService` gọi public API `AuditTrail` trong cùng transaction khi tạo,
sửa hồ sơ hoặc thay đổi cờ Social. Bản ghi chứa actor và danh sách tên trường
thay đổi, không chứa CCCD/số điện thoại/giá trị PII. Nếu audit không ghi
được, thay đổi hồ sơ rollback. Xem [Audit](../audit/README.md).

## Public query cho hợp đồng, chấm công và phép

`EmployeeQuery` cung cấp `summary(UUID)` gồm id, tenant, mã, tên, ngày vào làm và trạng thái, cùng `assignmentAt(UUID, LocalDate)` trả orgUnit/workSite hiệu lực. Query đọc PostgreSQL, không trả dữ liệu lương/giấy tờ/địa chỉ. Module tiêu thụ không truy cập `employee.internal` hoặc bảng nhân viên trực tiếp.

`GET /api/employees/{employeeId}/assignments` trả timeline điều động theo
`effectiveFrom` giảm dần, nhận tùy chọn `from`/`to` và áp dụng
`EMPLOYEE_ASSIGNMENT_READ` cùng data scope. Bản ghi đã đóng hoặc đã hủy vẫn
được giữ nguyên; mọi truy vấn quyết định assignment hiệu lực chỉ chọn
`status = 'ACTIVE'`.

`PUT /api/employees/{employeeId}/assignments/{assignmentId}` chỉ sửa đơn vị,
vị trí, công trình, quản lý, hình thức và lý do; ngày bắt đầu hiệu lực bất
biến để tránh thay đổi ngầm các khoảng liền kề. Endpoint kiểm tra scope nhân
viên, tenant đích và vị trí thuộc đơn vị đích. Hủy dùng
`POST .../{assignmentId}/cancel` với `reason` bắt buộc; bản ghi chuyển thành
`CANCELED`, metadata actor/thời điểm/lý do được lưu, dòng liền trước (nếu
kết thúc đúng đầu khoảng bị hủy) được mở rộng đến cuối khoảng đó. Audit và
event được ghi cùng transaction; không có thao tác hard-delete.

## Công ty mặc định cho phiên làm việc

`GET /api/me/company-context` (chỉ cần đăng nhập) trả
`{mode, source, companyId, companyCode, companyName}` để frontend luôn có một công ty mặc định.
`mode` lấy từ `crewlink.organization.company-mode` (xem README organization).
`SINGLE` → công ty đầu tiên (`source=FIRST`). `MULTIPLE` → tenant của nhân viên gắn với
tài khoản (`source=EMPLOYEE`), không có thì công ty đầu tiên; hệ thống chưa có công ty
nào thì `companyId=null`. Test: `CompanyContextIntegrationTest`,
`CompanyContextSingleModeIntegrationTest`.

## Báo cáo nhân sự (XS-03)

`GET /api/employees/tenants/{tenantId}/reports/workforce?from=&to=` (+ `/export` XLSX), quyền `EMPLOYEE_REPORT` (ADMIN, HR) với phạm vi COMPANY. Trả quân số đầu/cuối kỳ, tuyển mới, nghỉ việc, tỷ lệ nghỉ việc (nghỉ việc / quân số bình quân đầu-cuối kỳ), biến động theo tháng, cơ cấu theo đơn vị, cấp bậc và thâm niên. Tính từ `hired_at`/`terminated_at` (hồ sơ thiếu ngày vào làm dùng ngày tạo) và điều động hiệu lực tại ngày cuối kỳ. Khoảng tối đa 36 tháng. `PayoutAccountQuery` là API public cho module lương: trả tài khoản nhận lương chính đã giải mã, không dùng cho mục đích khác.
