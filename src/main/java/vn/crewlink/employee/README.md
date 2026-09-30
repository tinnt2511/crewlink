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
  - Ràng buộc: `EXCLUDE USING gist (employee_id WITH =, daterange(effective_from, effective_to, '[)') WITH &&)`.

### 3. REST API Endpoints:

| Method | Path | Quyền Yêu Cầu | Mô Tả |
|---|---|---|---|
| `GET` | `/api/employees` | `EMPLOYEE_READ` | Danh sách/tìm kiếm nhân viên (`?tenantId=&keyword=&status=`) |
| `GET` | `/api/employees/{id}` | `EMPLOYEE_READ` | Chi tiết hồ sơ nhân viên |
| `POST` | `/api/employees` | `EMPLOYEE_WRITE` | Tạo mới hồ sơ nhân viên |
| `PUT` | `/api/employees/{id}` | `EMPLOYEE_WRITE` | Cập nhật hồ sơ nhân viên |
| `POST` | `/api/employees/{id}/assignments` | `EMPLOYEE_ASSIGNMENT_WRITE` | Điều động nhân viên (phòng ban, vị trí, công trình, quản lý) |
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
