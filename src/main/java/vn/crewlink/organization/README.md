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
- Mỗi phiên bản đơn vị một cạnh `[:PARENT_OF {versionId, effectiveFrom, effectiveTo}]` (và `[:MANAGES]` cho trưởng đơn vị); đổi cha đóng cạnh cũ chứ không xóa, để tra cứu theo ngày đi đúng cây của ngày đó (xem README graph, mục 2c-bis).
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


## Core issues #1, #2, #3 — pháp nhân và tổ chức

### Công ty

`POST /api/organizations/tenants` nhận `code`, `name`, `taxCode` (<=30),
`address` (<=500), `legalRepresentative` (<=255). Code là định danh ổn định.
`PUT /api/organizations/tenants/{id}` nhận name và ba trường pháp lý tùy chọn,
không thay code. GET list/chi tiết trả đủ thông tin trên.
Migration V14 thêm các cột `tax_code`, `address`, `legal_representative`,
không sửa dữ liệu cũ. MapStruct `TenantMapper` tạo DTO.

Ghi tenant và cơ cấu tổ chức cần ORG_UNIT_WRITE + COMPANY scope phù hợp tenant;
tạo tenant mới cần COMPANY không giới hạn (scope_id null). Đây là ràng buộc
ngăn người chỉ quản lý nhân viên một phòng ban sửa cây để mở rộng quyền của mình.
Không hard-delete công ty hoặc cascade xóa dữ liệu nhân sự.

Cấu hình riêng công ty dùng API sẵn có `/api/settings/tenant` và các `SettingPatch`
(xem [Platform settings](../platform/setting.md)); không nhúng giá trị cấu hình
vào tenant DTO. Key được khai báo trong `OrganizationSettings`. Không đưa bí mật triển khai vào settings DB.

### Cơ cấu hiệu lực và công trình

API units/tree/versions và worksite CRUD đã tồn tại trước đợt xử lý này.
Danh sách units nay chọn phiên bản có hiệu lực hôm nay, không chọn nhầm phiên bản
mở nhưng chỉ có hiệu lực trong tương lai. Tree vẫn hỗ trợ `atDate`.

Worksite POST/PUT kiểm tra latitude [-90,90], longitude [-180,180], radiusM >= 1
(nếu có); status PUT chỉ nhận ACTIVE/INACTIVE. Ghi worksite cần WORKSITE_WRITE
và COMPANY phù hợp tenant. Domain events OrgUnitChanged, WorkSiteChanged và
các projector Neo4j tiếp tục hoạt động như trước.

### API query công khai

`OrganizationQuery` dùng JdbcTemplate đọc bảng của organization:

- `tenantOfUnit(UUID)` / `tenantOfWorkSite(UUID)` trả tenant hoặc ném lỗi 404.
- `descendants(UUID root, LocalDate date)` trả root và hậu duệ theo phiên bản
  hiệu lực tại date, chỉ nối trong cùng tenant. Recursive UNION tránh vòng lặp
  vô hạn nếu dữ liệu legacy có chu trình.

Employee dùng API này kiểm tra scope và nơi điều động, không truy vấn Neo4j
(vì projection có thể trễ) và không phụ thuộc organization.internal.

Tests: `OrgUnitIntegrationTest`, `WorkSiteIntegrationTest`,
`employee.CoreIssuesIntegrationTest` (pháp nhân, ngày hiệu lực, geofence,
không cho scoped writer mở rộng quyền bằng sửa tổ chức). Chạy `./mvnw clean verify`.

## CO-04 — Sơ đồ tổ chức và lịch sử cơ cấu

`GET /api/organizations/units/tree?tenantId={uuid}&atDate=YYYY-MM-DD`
trả danh sách gốc và `children` đệ quy, lấy trực tiếp PostgreSQL. `tenantId`
không truyền thì lấy mọi công ty; `atDate` không truyền thì dùng hôm nay.
Chỉ đưa phiên bản thỏa `effectiveFrom <= atDate < effectiveTo` vào cây
(`effectiveTo = null` nghĩa là chưa có ngày kết thúc). Đơn vị chưa hiệu lực
không xuất hiện; kết quả rỗng là `[]`. Gốc và các nhánh cùng cấp sắp xếp theo
`code`, sau đó UUID, để giữ vị trí ổn định giữa các lần tải.

Mỗi `OrgUnitTreeNode` gồm `id`, `tenantId`, `code`, `name`, `parentId`,
`headEmployeeId`, `effectiveFrom`, `effectiveTo`, `children`. Trưởng đơn vị
là người được gán trong phiên bản tại ngày xem, không phải phiên bản mới nhất.
Tên hồ sơ nhân viên được FE giải từ API Employee theo quyền/scope hiện có;
Organization không import Employee internal và không mở rộng quyền đọc hồ sơ.
Nếu không đọc được hồ sơ, FE hiển thị UUID đã có trong cây; chỉ `null` mới
được hiển thị là “Chưa bổ nhiệm”. Tên nhân viên là tên hồ sơ hiện tại, không
phải lịch sử đổi tên cá nhân.

`GET /api/organizations/units/{id}/versions` trả DTO `OrgUnitVersionResponse`
qua MapStruct, không serialize entity trực tiếp. Payload giữ các trường `id`,
`orgUnitId`, `parentId`, `name`, `headEmployeeId`, `effectiveFrom`, `effectiveTo`,
`createdAt`, `updatedAt`; thứ tự ngày bắt đầu giảm dần. ID không tồn tại trả
404 ProblemDetail. Cả hai API cần JWT và `ORG_UNIT_READ`; thiếu token trả 401,
thiếu permission trả 403, ngày/UUID không hợp lệ trả 400. Quyền đọc tổ chức
hiện kiểm tra permission; không suy diễn rằng đã lọc theo scope nhân viên.

FE `/organizations/structure` dùng chính snapshot cây để hiển thị chi tiết,
không dùng danh sách đơn vị hôm nay. Lịch sử hiển thị mã đơn vị cấp trên ổn
định và trưởng đơn vị, có nút xem cây tại ngày bắt đầu phiên bản. Phiên bản
mở trong tương lai được ghi “Chưa kết thúc”, không ghi nhầm “Hiện hành”.

Không đổi schema, migration hoặc payload domain event. Ghi cơ cấu vẫn đóng
phiên bản cũ bằng `saveAndFlush`, mở bản ghi mới và phát `OrgUnitChanged`;
Neo4j tiếp tục là projection bất đồng bộ, không dùng dựng lịch sử cây.

Kiểm thử: `OrgUnitIntegrationTest` dùng JWT thật, xác nhận đổi tên/cấp trên/
trưởng đơn vị trước và đúng biên ngày hiệu lực, cây rỗng trước ngày thành lập,
đóng phiên bản trong PostgreSQL, thứ tự lịch sử và lỗi 400/401/403/404.
Test projector hiện có dùng Awaitility kiểm tra node và cạnh Neo4j.
Chạy toàn bộ gate bằng JDK 25: `./mvnw clean verify`.

## Public query cho module nghiệp vụ

`OrganizationQuery` cho phép lấy tên tenant (`tenantName`) để sinh hợp đồng và geofence công trình (`workSiteFence`) để xác minh chấm công GPS. Bản ghi trả về chỉ gồm định danh, trạng thái, tọa độ và bán kính cần thiết; dữ liệu gốc vẫn trong PostgreSQL của organization. Module khác không import `organization.internal`.

## Chế độ công ty (một công ty / nhiều công ty)

Cấu hình triển khai `crewlink.organization.company-mode` (env `CREWLINK_COMPANY_MODE`),
enum `CompanyMode`, mặc định `MULTIPLE`:

- `SINGLE`: chỉ một công ty — công ty mặc định luôn là công ty tạo sớm nhất (`created_at, id`).
- `MULTIPLE`: nhiều công ty (tenants) — công ty mặc định là công ty của nhân viên đăng nhập;
  chưa có nhân viên/công ty thì dùng công ty đầu tiên.

Dùng cấu hình triển khai (không phải `SettingKey`) vì đây là thuộc tính toàn hệ thống,
không thuộc về một tenant hay user. `OrganizationQuery` thêm `companyMode()`,
`firstCompany()` và `company(UUID)`. Endpoint tổng hợp nằm ở module employee
(`GET /api/me/company-context`, xem README employee) vì cần tenant của nhân viên.

`OrganizationQuery.orgUnitVersionSnapshot(tenantId)` trả toàn bộ lịch sử phiên bản đơn vị (cha, tên, trưởng, hiệu lực) cho đối soát đồ thị theo tenant; `tenantIds()` liệt kê các công ty.
