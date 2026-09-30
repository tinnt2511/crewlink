# Module: Organization (`vn.crewlink.organization`)

## I. Giới Thiệu & Bối Cảnh Nghiệp Vụ
Module **Organization** chịu trách nhiệm quản lý cơ cấu tổ chức doanh nghiệp, bao gồm:
- **Pháp nhân (Tenants)**: Các công ty, chi nhánh hạch toán độc lập (gốc của cây tổ chức).
- **Đơn vị tổ chức (Org Units)**: Phòng ban, khối, trung tâm, chi nhánh phụ thuộc, tổ đội.
- **Phiên bản hiệu lực theo thời gian (Effective Dating - `OrgUnitVersion`)**: Quản lý lịch sử thay đổi tên đơn vị, cấp cha-con, và trưởng đơn vị theo từng thời kỳ mà không làm mất lịch sử dữ liệu quá khứ.
- **Địa điểm làm việc & Công trình (Work Sites)**: Địa chỉ, tọa độ GPS và bán kính Geofence phục vụ điểm danh, chấm công và điều động nhân sự.

---

## II. Public API & Domain Events

Tất cả các type ở package gốc `vn.crewlink.organization` là Public API:

### 1. Domain Events:
- **`OrgUnitChanged`** (Record):
  ```java
  public record OrgUnitChanged(
      UUID orgUnitId,
      UUID tenantId,
      String code,
      UUID versionId,
      UUID parentId,
      String name,
      UUID headEmployeeId,
      LocalDate effectiveFrom,
      LocalDate effectiveTo,
      Instant occurredAt
  )
  ```
  *Ý nghĩa*: Được phát ra khi một OrgUnit được tạo mới hoặc khi cập nhật phiên bản hiệu lực (tái cơ cấu).

- **`WorkSiteChanged`** (Record):
  ```java
  public record WorkSiteChanged(
      UUID workSiteId,
      UUID tenantId,
      String name,
      String address,
      BigDecimal lat,
      BigDecimal lng,
      Integer radiusM,
      String status,
      Instant occurredAt
  )
  ```
  *Ý nghĩa*: Được phát ra khi tạo mới hoặc chỉnh sửa thông tin địa điểm / công trình.

---

## III. Chi Tiết Triển Khai Nội Bộ (`*.internal`)

### 1. Database Schema, Migration & Seeder:
- **Vị trí Migration**: `src/main/resources/vn/crewlink/organization/db/migration/V1__create_organization_schema.sql`
- **Vị trí Seeder**: `src/main/resources/vn/crewlink/organization/db/seeder/seed_organization.sql`
- **Các bảng chính**:
  - `tenants`: `id` (UUIDv7 PK), `code` (VARCHAR 50 UNIQUE), `name` (VARCHAR 255).
  - `org_units`: `id` (UUID PK), `tenant_id` (FK), `code` (VARCHAR 50), `UNIQUE (tenant_id, code)`.
  - `org_unit_versions`: `id` (UUID PK), `org_unit_id` (FK), `parent_id` (FK), `name`, `head_employee_id`, `effective_from`, `effective_to`. Ràng buộc chống chồng lấn: `EXCLUDE USING gist (org_unit_id WITH =, daterange(effective_from, effective_to, '[)') WITH &&)`.
  - `work_sites`: `id` (UUID PK), `tenant_id` (FK), `name`, `address`, `lat`, `lng`, `radius_m`, `status`.

### 2. Services & Logic Nghiệp Vụ:
- **`OrgUnitService`**:
  - `createOrgUnit(CreateOrgUnitRequest)`: Lưu `OrgUnit` + `OrgUnitVersion`, phát `OrgUnitChanged`.
  - `updateVersion(UUID, UpdateOrgUnitVersionRequest)`: Tìm phiên bản hiện hành (`effectiveTo IS NULL`), gọi `current.closeAt(effectiveFrom)` rồi `saveAndFlush(current)` trước khi insert phiên bản mới (tránh vi phạm exclusion constraint), phát `OrgUnitChanged`.
  - `getTree(UUID tenantId, LocalDate atDate)`: Lấy cây tổ chức tại một thời điểm cụ thể.
- **`TenantService`**: CRUD Tenant/Công ty.
- **`WorkSiteService`**: CRUD Công trình/Địa điểm, phát `WorkSiteChanged`.

### 3. REST API Endpoints:

| Method | Path | Quyền Yêu Cầu | Mô Tả |
|---|---|---|---|
| `GET` | `/api/organizations/tenants` | `ORG_UNIT_READ` | Danh sách pháp nhân / công ty |
| `POST` | `/api/organizations/tenants` | `ORG_UNIT_WRITE` | Tạo công ty mới |
| `GET` | `/api/organizations/units` | `ORG_UNIT_READ` | Danh sách phẳng các phòng ban/đơn vị |
| `GET` | `/api/organizations/units/tree` | `ORG_UNIT_READ` | Cây sơ đồ tổ chức (hỗ trợ `?atDate=YYYY-MM-DD`) |
| `GET` | `/api/organizations/units/{id}/versions` | `ORG_UNIT_READ` | Lịch sử các phiên bản hiệu lực của đơn vị |
| `POST` | `/api/organizations/units` | `ORG_UNIT_WRITE` | Tạo đơn vị tổ chức mới |
| `POST` | `/api/organizations/units/{id}/version` | `ORG_UNIT_WRITE` | Tái cơ cấu / Đổi phiên bản hiệu lực |
| `GET` | `/api/organizations/worksites` | `WORKSITE_READ` | Danh sách công trình & địa điểm |
| `POST` | `/api/organizations/worksites` | `WORKSITE_WRITE` | Tạo công trình mới |
| `PUT` | `/api/organizations/worksites/{id}` | `WORKSITE_WRITE` | Cập nhật thông tin công trình |

---

## IV. Phân Quyền & Bảo Mật

- **Permissions yêu cầu**:
  - `ORG_UNIT_READ`: ADMIN, HR, MANAGER, EMPLOYEE
  - `ORG_UNIT_WRITE`: ADMIN, HR
  - `WORKSITE_READ`: ADMIN, HR, MANAGER, EMPLOYEE
  - `WORKSITE_WRITE`: ADMIN, HR
- Migration phân quyền: [**`V6__seed_org_and_employee_permissions.sql`**](../../../../resources/db/migration/V6__seed_org_and_employee_permissions.sql).

---

## V. Tích Hợp Đồ Thị (Neo4j Integration)

Sự kiện `OrgUnitChanged` và `WorkSiteChanged` được đồng bộ một chiều sang Neo4j bởi `OrgUnitProjector` trong module `graph`:
- `MERGE (o:OrgUnit {id: $orgUnitId})`
- Cập nhật cạnh `[:PARENT_OF]` và xóa quan hệ cha cũ nếu có điều chỉnh phân cấp.
- `MERGE (w:WorkSite {id: $workSiteId})`

---

## VI. Hướng Dẫn Kiểm Thử

- **Integration Test**: `vn.crewlink.organization.OrgUnitIntegrationTest` (Chạy Testcontainers Postgres + Neo4j).
- Lệnh chạy test:
  ```bash
  export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
  ./mvnw test -Dtest=OrgUnitIntegrationTest
  ```

## Khai báo permissions/settings của module

`OrganizationPermissions`, `OrganizationSettings` là các class khai báo thuộc module này. Thêm định nghĩa
vào danh sách trả về của patch rồi chạy `./crew upgrade` để đồng bộ DB.
Xem [hướng dẫn và chính sách upgrade](../platform/upgrade.md).

## Phụ thuộc Platform

API dùng chung/settings/upgrade thuộc `vn.crewlink.platform`, thay cho các
package shared/setting/upgrade trước đây. Xem [Platform](../platform/README.md).
