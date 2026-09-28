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
    │   │   ├── shared/                    # API dùng chung — không có shared.internal
    │   │   │   ├── BaseEntity.java        #   id (UUIDv7) + createdAt/updatedAt cho mọi aggregate root
    │   │   │   └── GlobalExceptionHandler.java  # ProblemDetail cho lỗi (RFC 7807)
    │   │   │
    │   │   ├── organization/              # Tenant & Tổ chức
    │   │   │   ├── package-info.java      #   chưa có API công khai — xem ghi chú trong file
    │   │   │   └── internal/
    │   │   │       ├── Tenant.java        #   pháp nhân (companies)
    │   │   │       ├── OrgUnit.java       #   node cây tổ chức
    │   │   │       ├── OrgUnitVersion.java#   phiên bản có hiệu lực của OrgUnit (effective dating)
    │   │   │       └── WorkSite.java      #   công trình/địa điểm, geofence
    │   │   │
    │   │   ├── employee/                  # Hồ sơ nhân sự, Vị trí & Chức danh, Quá trình công tác
    │   │   │   ├── package-info.java
    │   │   │   ├── EmployeeAssignmentChanged.java  # API công khai duy nhất: event điều động
    │   │   │   └── internal/
    │   │   │       ├── Employee.java
    │   │   │       ├── JobLevel.java / Position.java
    │   │   │       ├── EmployeeAssignment.java     #   effective dating, exclusion constraint
    │   │   │       ├── EmployeeAssignmentService.java   # đóng assignment cũ, mở mới, publish event
    │   │   │       ├── EmployeeAssignmentController.java# POST /api/employees/{id}/assignments
    │   │   │       └── *Repository.java, *Request/Response.java
    │   │   │
    │   │   ├── graph/                     # Read model Neo4j (đồng bộ một chiều từ Postgres)
    │   │   │   ├── package-info.java
    │   │   │   └── internal/
    │   │   │       ├── Neo4jConfig.java / Neo4jProperties.java
    │   │   │       └── EmployeeAssignmentProjector.java  # @ApplicationModuleListener, MERGE idempotent
    │   │   │
    │   │   └── iam/                       # IAM & Phân quyền — placeholder, xem Sprint 1
    │   │       ├── package-info.java
    │   │       └── internal/
    │   │           └── SecurityConfig.java  # TẠM: permit-all, sẽ thay bằng JWT + RBAC thật
    │   │
    │   └── resources/
    │       ├── application.yml
    │       └── db/migration/
    │           ├── V1__create_organization_schema.sql
    │           ├── V2__create_employee_schema.sql
    │           └── V3__create_modulith_event_publication.sql  # outbox của Spring Modulith (ADR-006)
    │
    └── test/java/vn/crewlink/
        ├── CrewlinkApplicationTests.java
        ├── ModularityTests.java           # ApplicationModules.verify() — ranh giới module
        └── employee/
            └── EmployeeAssignmentIntegrationTest.java  # Testcontainers, luồng điều động end-to-end
```

**Quy ước module (Spring Modulith):** mỗi package con trực tiếp của
`vn.crewlink` là một module. Package con `internal` là chi tiết triển khai —
module khác không được import. Mọi thứ ở package gốc của module (ví dụ
`vn.crewlink.employee.EmployeeAssignmentChanged`) là API công khai. Ranh
giới này được kiểm tra tự động bởi `ModularityTests`.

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
- **`iam.internal.SecurityConfig` permit-all là tạm thời** — sẽ bị thay khi
  làm IAM thật (JWT + RBAC + scope theo ADR-004).

## Trạng thái Sprint

- ✅ **Sprint 0**: scaffold, 5 module, migration effective-dating, luồng điều
  động → event → projector Neo4j, `ModularityTests`, integration test,
  `mvn clean verify` xanh.
- 🚧 **Sprint 1**: IAM thật (đăng nhập SĐT + Argon2id, JWT access/refresh,
  RBAC + scope) — đang triển khai.
