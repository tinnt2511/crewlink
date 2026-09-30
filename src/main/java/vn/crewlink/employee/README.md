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
