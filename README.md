# CrewLink

Quản trị và kết nối nhân sự. Modular monolith trên Spring Boot, xây theo
[HRM Core — PRD · ADR · ERD](../HRM%20Core%20—%20PRD%20·%20ADR%20·%20ERD.pdf):
Postgres là nguồn dữ liệu gốc, Neo4j là read model đồ thị đồng bộ một chiều
qua domain event.

## Yêu cầu môi trường

- **Java 25** — máy dev có thể chỉ cài JDK khác mặc định; cài qua Homebrew nếu
  cần: `brew install openjdk@25`. Tool này không được symlink vào
  `/opt/homebrew` (keg-only), nên phải trỏ `JAVA_HOME` thủ công khi chạy Maven:

  ```bash
  export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
  ```

- **Docker** (Docker Desktop hoặc tương đương) — chạy hạ tầng local và
  Testcontainers cho integration test.
- Không cần cài Maven riêng — dùng Maven Wrapper (`./mvnw`) đi kèm repo.

## Chạy local

1. Bật hạ tầng (Postgres, Redis, Neo4j, object storage):

   ```bash
   docker compose up -d
   docker compose ps   # đợi tới khi cả 4 service "healthy"
   ```

   | Service | Cổng host | Ghi chú |
   |---|---|---|
   | Postgres 16 | `5442` (không phải 5432 mặc định) | tránh đụng cổng với container Postgres của project khác trên cùng máy |
   | Redis 7 | `6379` | |
   | Neo4j 5 Community | `7474` (HTTP/Browser), `7687` (Bolt) | user `neo4j`, pass `crewlink123` |
   | SeaweedFS (S3 gateway) | `9000` | thay cho MinIO — xem [Vì sao không dùng MinIO](#vì-sao-không-dùng-minio) |

2. Chạy app:

   ```bash
   export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
   ./mvnw spring-boot:run
   ```

   App nghe ở cổng **8088** (không phải 8080 mặc định — tránh đụng độ máy
   dev). Flyway tự chạy migration khi khởi động. Kiểm tra:

   ```bash
   curl http://localhost:8088/actuator/health
   ```

3. Tắt hạ tầng khi xong: `docker compose down` (thêm `-v` nếu muốn xoá luôn
   volume dữ liệu).

## Lệnh phát triển & Quản lý nhanh (CLI `crew` & `make`)

Repo đi kèm script `./crew` và `Makefile` để bạn thao tác nhanh:

### 1. Dành cho thành viên mới (Onboarding):
```bash
make setup      # (hoặc: ./crew setup) — Cài đặt lệnh 'crew' vào PATH để gõ trực tiếp
```

### 2. Các lệnh thông dụng:

| Thao tác | Dùng lệnh `crew` | Dùng lệnh `make` |
| :--- | :--- | :--- |
| **Bật hạ tầng Docker** | `crew up` | `make up` |
| **Tắt hạ tầng Docker** | `crew down` | `make down` |
| **Chạy ứng dụng Backend** | `crew run` | `make run` |
| **Chạy toàn bộ Test** | `crew test` | `make test` |
| **Tạo Migration theo module** | `crew migrate:create <module> <tên>` | `make migrate-create module=<module> name=<tên>` |
| **Đồng bộ permissions/settings** | `crew upgrade` | `make upgrade` |
| **Chạy Migration** | `crew migrate` | `make migrate` |
| **Nạp dữ liệu mẫu (Seed)** | `crew seed` | `make seed` |
| **Reset Database** | `crew reset` | `make reset` |
| **Export Module ra .zip** | `crew export <module>` | `make export module=<module>` |
| **Gộp & Export SQL Module** | `crew export-sql <module>` | `make export-sql module=<module>` |
| **Export Tài liệu Modulith** | `crew export-docs` | `make export-docs` |
| **Resolve Dependencies** | `crew resolve` | `make resolve` |

### Đổi cổng / kết nối

Mọi giá trị kết nối đều override được qua biến môi trường (xem
[application.yml](src/main/resources/application.yml)): `DB_HOST`,
`DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`,
`REDIS_PORT`, `NEO4J_URI`, `NEO4J_USERNAME`, `NEO4J_PASSWORD`,
`OBJECT_STORAGE_*`, `SERVER_PORT`.

## Chạy test

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
./mvnw clean verify
```

`verify` tự khởi động Postgres + Neo4j riêng qua Testcontainers cho
integration test (độc lập với stack `docker compose` ở trên) — cần Docker
đang chạy. Không cần bật `docker compose up` trước khi test.

## Cây thư mục

```
crewlink/
├── compose.yaml                  # Hạ tầng local: postgres, redis, neo4j, object storage
├── docker/seaweedfs-s3.json      # Identity/access key cho S3 gateway (SeaweedFS)
├── pom.xml
└── src/
    ├── main/
    │   ├── java/vn/crewlink/
    │   │   ├── CrewlinkApplication.java
    │   │   │
    │   │   ├── platform/                  # Hạ tầng chung, Settings và Upgrade
    │   │   │   ├── BaseEntity.java        #   id (UUIDv7) + createdAt/updatedAt cho mọi aggregate root
    │   │   │   └── GlobalExceptionHandler.java  # ProblemDetail cho lỗi (RFC 7807)
    │   │   │
    │   │   ├── organization/              # Tenant & Tổ chức — chưa có API công khai (xem ghi chú package-info)
    │   │   │   ├── package-info.java
    │   │   │   └── internal/
    │   │   │       ├── tenant/            #   Tenant.java — pháp nhân (companies)
    │   │   │       ├── unit/              #   OrgUnit.java, OrgUnitVersion.java — cây tổ chức + effective dating
    │   │   │       └── worksite/          #   WorkSite.java — công trình/địa điểm, geofence
    │   │   │
    │   │   ├── employee/                  # Hồ sơ nhân sự, Vị trí & Chức danh, Quá trình công tác
    │   │   │   ├── package-info.java
    │   │   │   ├── EmployeeAssignmentChanged.java  # API công khai duy nhất: event điều động
    │   │   │   └── internal/
    │   │   │       ├── profile/           #   Employee.java, EmployeeRepository.java
    │   │   │       ├── position/          #   JobLevel.java, Position.java
    │   │   │       └── assignment/        #   EmployeeAssignment* (entity/repo/service/controller/dto) —
    │   │   │                              #   effective dating, exclusion constraint, publish event
    │   │   │
    │   │   ├── graph/                     # Read model Neo4j (đồng bộ một chiều từ Postgres)
    │   │   │   ├── package-info.java
    │   │   │   └── internal/
    │   │   │       ├── Neo4jConfig.java / Neo4jProperties.java
    │   │   │       └── EmployeeAssignmentProjector.java  # @ApplicationModuleListener, MERGE idempotent
    │   │   │
    │   │   └── iam/                       # IAM & Phân quyền
    │   │       ├── package-info.java
    │   │       └── internal/
    │   │           ├── security/          #   SecurityConfig, JwtConfig/Properties/Service,
    │   │           │                      #   PermissionsJwtAuthenticationConverter, ProblemDetail*Handler,
    │   │           │                      #   PasswordEncoderConfig
    │   │           ├── auth/              #   AuthController/Service, Login/RefreshRequest,
    │   │           │                      #   TokenPairResponse, RefreshToken* (xoay vòng + reuse guard)
    │   │           ├── user/              #   User.java, UserRepository.java (public — dùng bởi auth/security)
    │   │           └── role/              #   Role, Permission, RoleAssignment* (public — dùng bởi auth)
    │   │
    │   └── resources/
    │       ├── application.yml
    │       └── vn/crewlink/{module}/db/migration/   # colocate migration theo module, không còn 1 thư mục
    │                                                  # db/migration dùng chung — xem DynamicFlywayMigrationConfig
    │                                                  # (auto-quét classpath, application.yml không khai báo locations)
    │
    └── test/java/vn/crewlink/
        ├── CrewlinkApplicationTests.java
        ├── ModularityTests.java           # ApplicationModules.verify() — ranh giới module
        ├── employee/
        │   └── EmployeeAssignmentIntegrationTest.java  # Testcontainers, luồng điều động (kèm JWT thật)
        └── iam/
            └── AuthIntegrationTest.java    # login, refresh xoay vòng, phát hiện reuse, logout
```

**Quy ước module (Spring Modulith):** mỗi package con trực tiếp của
`vn.crewlink` là một module. Package con `internal` là chi tiết triển khai —
module khác không được import. Mọi thứ ở package gốc của module (ví dụ
`vn.crewlink.employee.EmployeeAssignmentChanged`) là API công khai. Ranh
giới này được kiểm tra tự động bởi `ModularityTests`.

**Sub-package trong module (package theo sub-domain, không theo layer):**
Spring Modulith chỉ nhìn tới cấp module (`iam` là một khối) — nó không quan
tâm cấu trúc bên trong `internal`. Việc chia thêm 1 cấp (như
`organization.internal.tenant`, `employee.internal.assignment`,
`iam.internal.auth`...) thuần là quyết định đọc-hiểu cho người, áp dụng
khi số file trong 1 module vượt ngưỡng khó quét (~8-10 file). `organization`,
`employee`, `iam` đã chia; `graph` còn ít file nên vẫn để
phẳng — chia sớm ở quy mô đó là over-engineering. **Không** chia theo layer
kỹ thuật (`controller/`, `service/`, `repository/`) — nguyên tắc là: đổi 1
tính năng thường đụng cả 4 layer cùng lúc, gom theo layer sẽ rải thay đổi
ra khắp nơi thay vì gọn trong 1 thư mục.

Cái giá của việc chia sub-package: type nào được dùng **chéo sub-package
trong cùng module** phải là `public` (Java package-private không còn đủ).
Ví dụ `User`, `UserRepository` (`iam.internal.user`) phải `public` vì
`AuthService` (`iam.internal.auth`) và `JwtService` (`iam.internal.security`)
cần import chúng. Type chỉ dùng nội bộ trong 1 sub-package (`AuthService`,
`AuthController`...) vẫn giữ package-private.

## Quyết định kiến trúc đáng chú ý (khác biệt so với tài liệu gốc)

- **Neo4j làm read model đồ thị**: không có trong PDF ERD gốc (PDF chỉ tả
  Redis queue + outbox) — coi đây là quyết định mới hơn, đã chốt riêng cho
  CrewLink.
- **Vì sao không dùng MinIO**: MinIO khóa hoàn toàn phân phối image
  Docker/binary công khai (2025+ licensing). Dùng SeaweedFS's S3 gateway
  thay thế — cùng S3 API nên `io.minio` Java client không cần đổi.
- **Spring Modulith 2.1.1**, không phải bản 1.4.1 mà Maven Central search
  trả về mặc định — 1.4.x nhắm Spring Boot 3.x, không tương thích
  Boot 4/Hibernate 7.
- **JWT tự phát hành (HS256), không phải OAuth2/OIDC provider ngoài** —
  hợp lý cho single-tenant/single-instance (ADR-002): `NimbusJwtEncoder`/
  `NimbusJwtDecoder` với khoá đối xứng (`crewlink.jwt.secret`), không cần
  authorization server riêng.
- **Số điện thoại đăng nhập nằm trên `users.phone`, không phải
  `employees.phone`** — tách "identity" (duy nhất, dùng để đăng nhập) khỏi
  "contact info" (không bắt buộc duy nhất — công nhân công trình có thể
  dùng chung số liên hệ).
- **Chưa thực thi phạm vi dữ liệu (scope) theo ADR-004** — `role_assignments`
  đã có `scope_type`/`scope_id`, nhưng chưa có service giải scope thành
  danh sách `employee_id` qua cây tổ chức. Việc này cần `iam` đọc dữ liệu
  của `organization`/`employee`, hiện đang là `internal` của module khác
  nên chưa làm được mà không phá ranh giới module — cần `organization`/
  `employee` công bố API/query type ở package gốc trước, hoặc một read
  model riêng nạp qua `OrgUnitChanged`/`EmployeeAssignmentChanged`.
  `@PreAuthorize` hiện chỉ kiểm tra permission (RBAC thuần), chưa kiểm
  tra scope.
- **Không seed user + password trong migration Flyway** — migration chạy
  trên mọi môi trường kể cả máy khách hàng thật (ADR-002: single-tenant,
  hạ tầng khách hàng); seed roles/permissions/role_permissions (dữ liệu
  tham chiếu) là an toàn, nhưng seed 1 user thật với password đã biết thì
  không. Tài khoản dev/test được tạo qua `JdbcTemplate` trực tiếp trong
  test (xem `AuthIntegrationTest`), không qua migration.

## Trạng thái Sprint

- ✅ **Sprint 0**: scaffold, 5 module, migration effective-dating, luồng điều
  động → event → projector Neo4j, `ModularityTests`, integration test,
  `mvn clean verify` xanh.
- ✅ **Sprint 1**: IAM — đăng nhập số điện thoại + Argon2id, JWT access
  15 phút + refresh token xoay vòng (phát hiện tái sử dụng token đã thay
  thế), RBAC theo permission (`@PreAuthorize`), lỗi 401/403 trả
  `ProblemDetail`. **Chưa làm**: thực thi scope (self/org_unit/work_site/
  company), workflow phê duyệt, mã hoá trường nhạy cảm.

## Khai báo permission và setting theo module

Mỗi module có class `*Permissions implements PermissionPatch` và/hoặc
`*Settings implements SettingPatch`. Thêm khai báo trong class rồi chạy:

```bash
./crew upgrade
# Hoặc make upgrade
```

Lệnh compile, chạy Flyway, đồng bộ danh mục và thoát; chỉ cần PostgreSQL.
Không tạo trùng bản ghi, không ghi đè cấu hình tenant/user đã lưu. Không cần
migration riêng để thêm một permission hoặc key mới.

Xem [hướng dẫn đầy đủ, ví dụ class và chính sách đồng bộ](src/main/java/vn/crewlink/platform/upgrade.md),
[API Settings](src/main/java/vn/crewlink/platform/setting.md) và
[phân quyền IAM](src/main/java/vn/crewlink/iam/README.md).

Kết nối DB/Redis và secret triển khai vẫn dùng biến môi trường trong
`application.yml`, không đưa vào danh mục user/tenant settings.

## Module Platform

`shared`, `setting`, `upgrade` đã được hợp nhất thành `platform`. Dùng import
`vn.crewlink.platform.*` và dependency `platform`; IAM đăng ký tác vụ upgrade
qua SPI để không tạo phụ thuộc vòng. [Kiến trúc và hướng dẫn nâng cấp DB](src/main/java/vn/crewlink/platform/README.md).
