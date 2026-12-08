# AGENTS.md — Quy tắc cho AI coding agent trong repo CrewLink

Áp dụng cho mọi AI agent (Claude Code, Codex, Cursor...) khi đọc/sửa code
trong repo này. Đọc [README.md](README.md) trước để có bối cảnh đầy đủ
(kiến trúc, cây thư mục, trạng thái sprint) — file này chỉ nêu **luật bắt
buộc** và các bẫy đã biết, không lặp lại nội dung README.

## 1. Ranh giới module (quan trọng nhất)

CrewLink là modular monolith dùng **Spring Modulith**. Mỗi package con
trực tiếp của `vn.crewlink` (`platform`, `organization`, `employee`, `iam`,
`storage`, `graph`) là một module.

- Package gốc của module = **API công khai** (class, record, event ở đó
  module khác được phép import).
- Package con `xxx.internal` = **chi tiết triển khai riêng**, tuyệt đối
  **không import từ module khác vào đây**, kể cả khi có vẻ tiện lợi.
- Giao tiếp chéo module **chỉ qua**: (a) class/record ở package gốc, hoặc
  (b) domain event + `ApplicationEventPublisher` / `@ApplicationModuleListener`
  (xem `LeaveDecided` → `DailyAttendanceService`).
- `organization` **chưa có API Java công khai** ở Sprint 0 — module khác
  chỉ được tham chiếu `orgUnitId` / `workSiteId` như UUID thuần (FK tầng
  DB), không tạo dependency Java sang `organization.internal`.
- **Sau bất kỳ thay đổi nào chạm vào cấu trúc package/import chéo module**,
  chạy `ModularityTests` (`modules.verify()`) — coi đây là gate bắt buộc,
  không phải optional. Build coi như fail nếu test này đỏ.
- Class trong `internal` mặc định **package-private** (không thêm
  `public` trừ khi Spring cần, ví dụ `@Entity`/`@RestController` đôi khi
  yêu cầu). Giữ nguyên convention này khi thêm class mới.
- Module lớn (~8-10 file trở lên) có thể chia thêm 1 cấp **sub-package
  theo sub-domain** bên trong `internal` (vd. `iam.internal.auth`,
  `.security`, `.user`, `.role`) — **không theo layer kỹ thuật**
  (`controller/`, `service/`, `repository/`). Spring Modulith không quan
  tâm cấu trúc này (nó chỉ nhìn tới cấp module), đây thuần là quyết định
  đọc-hiểu. Module ít file (`organization`, `employee`, `graph`)
  cứ để phẳng — chia sớm là over-engineering. **Cái giá:** type dùng chéo
  sub-package trong cùng module (vd. `User` ở `iam.internal.user` được
  `AuthService` ở `iam.internal.auth` import) bắt buộc phải `public` —
  package-private không còn đủ giữa 2 sub-package khác nhau.

## 2. Entity & dữ liệu

- Mọi aggregate root **phải extend `vn.crewlink.platform.BaseEntity`**
  (id UUIDv7 do Hibernate sinh + `createdAt`/`updatedAt` tự động). Không
  tự khai báo `@Id` riêng.
- Entity có tính chất "thay đổi theo thời gian" (tổ chức, điều động...)
  dùng pattern **effective dating** như `OrgUnitVersion` /
  `EmployeeAssignment`: đóng bản ghi cũ (`effectiveTo`), mở bản ghi mới,
  dựa vào **exclusion constraint** ở DB để chặn chồng lấn — không tự chế
  logic kiểm tra overlap ở tầng ứng dụng.
- Khi close-cũ-rồi-insert-mới trong cùng transaction, nhớ
  `saveAndFlush()` bản ghi đóng **trước** khi insert bản ghi mới (xem
  comment trong `EmployeeAssignmentService.reassign`) — thứ tự flush mặc
  định của Hibernate (insert trước update) có thể làm exclusion
  constraint reject nhầm.
- **Postgres là nguồn dữ liệu gốc và là kho dữ liệu duy nhất cho truy vấn
  quan hệ.** Module `graph` không có read model riêng: mọi truy vấn cây tổ
  chức/phạm vi/người duyệt/gợi ý thay ca/truy vết là SQL (CTE đệ quy) đọc
  thẳng bảng gốc, chỉ đọc (xem `graph/README.md`). Không thêm cơ sở dữ liệu
  đồ thị hay bảng chiếu đồng bộ bằng event cho các truy vấn này; cần chỉ mục
  thì thêm migration vào module sở hữu bảng.
- Migration DB dùng **Flyway**, file `V{n}__mô_tả.sql` đặt trong
  `src/main/resources/vn/crewlink/{module}/db/migration/` (colocate theo
  module, không còn một thư mục `db/migration` phẳng dùng chung). Tạo file
  mới bằng `crew migrate:create <module> <tên>` (tự tính version `V{n}` kế
  tiếp) thay vì tự tay đặt tên. Danh sách `locations` của Flyway **không**
  khai báo trong `application.yml` — `vn.crewlink.platform
  .DynamicFlywayMigrationConfig` tự quét `classpath*:vn/crewlink/**/db/
  migration/*.sql` lúc khởi động, nên module mới thêm `db/migration` là tự
  được nạp, không cần sửa `application.yml`. **Không sửa migration đã có**
  (đã chạy ở môi trường khác) — luôn thêm file version mới.
- Migration chạy trên **mọi** môi trường kể cả hạ tầng khách hàng thật
  (ADR-002: single-tenant). Seed **dữ liệu tham chiếu** (roles,
  permissions, danh mục...) trong migration là bình thường (xem
  `V5__seed_iam_reference_data.sql`), nhưng **không bao giờ seed user/tài
  khoản thật với password đã biết** vào migration — dữ liệu dev/test loại
  này tạo qua `JdbcTemplate` trong test, không qua Flyway.

## 3. Lỗi & mapping

- Lỗi trả về client qua `GlobalExceptionHandler` (`@RestControllerAdvice`)
  dùng `ProblemDetail` (RFC 7807). Thêm `@ExceptionHandler` mới vào đây
  thay vì tự try/catch trong controller.
- Mapping entity ↔ DTO dùng **MapStruct** (annotation processor đã cấu
  hình cùng Lombok binding trong `pom.xml`) — không viết mapper thủ công
  lặp lại logic MapStruct đã cover.

## 4. Bảo mật (IAM) — JWT + RBAC thật, scope enforcement theo cây tổ chức ở chấm công/nghỉ phép/lương

`iam.internal.security.SecurityConfig` (Sprint 1) yêu cầu JWT bearer token
hợp lệ cho mọi request trừ `/api/auth/**` và các path public liệt kê trong
`PUBLIC_PATHS`. Khi thêm endpoint mới:

- Mặc định endpoint mới **yêu cầu authentication** (không permit-all) —
  không cần làm gì thêm để có việc này, `anyRequest().authenticated()` đã
  bao trùm.
- Muốn giới hạn theo permission: thêm `@PreAuthorize("hasAuthority('CODE')")`
  trên method controller (xem `EmployeeAssignmentController.reassign`) và
  khai báo permission trong class `*Permissions implements PermissionPatch`
  của module, rồi chạy `crew upgrade` để đồng bộ DB. Không sửa migration cũ.
  Settings khai báo qua `SettingPatch` trong `vn.crewlink.platform`.
  Xem `src/main/java/vn/crewlink/platform/upgrade.md`.
- **Scope enforcement (ADR-004) mới áp ở chấm công, nghỉ phép, lương
  (`payroll`, `salary`)**; các module khác (roster, hợp đồng...) vẫn chỉ có
  COMPANY/SELF qua `DataScopeService.grants`, đừng giả định scope đã lọc sẵn.
  `@PreAuthorize` chỉ kiểm tra "có permission hay không"; "được xem nhân viên
  này không" do service quyết định bằng `DataScopeService.canAccess(...)`
  (một nhân viên) hoặc `visible(...)` (lọc danh sách): COMPANY → tất cả,
  SELF → chính mình, ORG_UNIT → cây con người đó quản lý trong đúng khoảng
  ngày (`graph.ScopeQuery`, qua cổng `iam.ManagedEmployees` để không tạo vòng
  phụ thuộc module). Thêm danh sách/endpoint đọc dữ liệu theo nhân viên thì phải lọc
  bằng hai hàm này, không dùng `requireCompany` cho dữ liệu cá nhân.
- Lỗi 401 (thiếu/sai token) và 403 (thiếu quyền) được Security filter
  chain xử lý riêng qua `ProblemDetailAuthenticationEntryPoint` /
  `ProblemDetailAccessDeniedHandler` (không đi qua
  `GlobalExceptionHandler` vì Security filter chạy trước
  DispatcherServlet) — sửa 2 file đó nếu cần đổi format lỗi 401/403.
- Test endpoint cần auth: seed 1 user qua `JdbcTemplate` (không qua
  migration — xem mục 2 và `AuthIntegrationTest`/
  `EmployeeAssignmentIntegrationTest.seedUserAndLogin()`), gọi thật
  `/api/auth/login`, gắn `Authorization: Bearer <token>` vào request.

## 5. Version bị pin có chủ đích — không "nâng cấp" tự động

- **Spring Modulith 2.1.1**, không phải bản mới nhất Maven Central hay
  gợi ý mặc định (1.4.x chỉ tương thích Boot 3.x, không tương thích
  Boot 4/Hibernate 7 mà repo này dùng).
- **SeaweedFS** (S3 gateway) thay cho MinIO vì licensing 2025+ khoá phân
  phối MinIO công khai — client Java vẫn là `io.minio` (cùng S3 API).
  Không đề xuất quay lại MinIO server.
- Thay đổi các version này phải có lý do rõ ràng kèm giải thích, không
  chỉ vì "bản mới hơn".

## 6. Môi trường & lệnh chạy (agent cần biết để tự chạy/test)

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
./mvnw clean verify        # test — tự bật Postgres+Redis qua Testcontainers, KHÔNG cần docker compose up trước
./mvnw spring-boot:run     # chạy app — cần docker compose up -d trước (xem README)
```

- JDK 25 thường **không phải** JDK mặc định trên máy dev (keg-only qua
  Homebrew) → luôn set `JAVA_HOME` trước khi gọi `mvnw`, đừng giả định
  `java -version` hệ thống đã đúng.
- App nghe cổng **8088** (không phải 8080). Postgres local nghe
  **5442** (không phải 5432) để tránh đụng container khác trên máy.
- Sau khi sửa code, **luôn chạy `./mvnw clean verify` trước khi coi task
  là xong** — đây là cách duy nhất verify cả `ModularityTests` lẫn
  integration test Testcontainers.

## 7. Style code quan sát được trong repo — giữ nhất quán

- Indent bằng **tab**, không phải space.
- Javadoc/comment giải thích **lý do (why)**, không diễn giải lại code
  (what) — viết bằng **tiếng Việt**; tên class/field/method vẫn tiếng
  Anh. Xem `EmployeeAssignmentService`, `package-info.java` làm mẫu.
- Constructor injection thủ công (không `@RequiredArgsConstructor` của
  Lombok cho service/controller có Spring inject) — field/param rõ ràng,
  không dùng field injection (`@Autowired` trên field).
- Class trong `.internal` không thêm modifier `public` nếu không bắt
  buộc.

## 8. Quy tắc tài liệu hóa (README cho từng Module)

- **Mỗi module bắt buộc phải có file `README.md` riêng** nằm tại thư mục gốc của module (vd: `vn/crewlink/organization/README.md`, `vn/crewlink/employee/README.md`, `vn/crewlink/graph/README.md`, `vn/crewlink/iam/README.md`, `vn/crewlink/platform/README.md`).
- **Nội dung README phải ghi CÀNG CHI TIẾT CÀNG TỐT**:
  - Bối cảnh nghiệp vụ & invariant rules.
  - Danh sách Public API & Domain Events (payload, ý nghĩa).
  - Chi tiết Database Schema, Tables, Migrations liên quan.
  - REST API Endpoints (Path, Method, Quyền yêu cầu, DTO).
  - Truy vấn quan hệ (module `graph`) hoặc Event consumer (nếu có).
  - Hướng dẫn chạy Integration Tests.
- Khi thêm mới hoặc thay đổi bất kỳ tính năng/endpoint/event/migration nào của module, **BẮT BUỘC** phải cập nhật `README.md` của module đó trước khi kết thúc task.

## 9. Quy tắc bắt buộc viết Test Function (Mandatory Testing)

- **Mọi chức năng, service, controller, event listener mới BẮT BUỘC phải có test function đi kèm.**
- Không coi bất kỳ thay đổi nào là hoàn tất nếu thiếu test hoặc test chưa pass 100%.
- **Yêu cầu với Integration Test (Testcontainers)**:
  - Test end-to-end qua `TestRestTemplate` kèm JWT Token thật.
  - Xác nhận dữ liệu trong PostgreSQL (bao gồm hiệu lực *Effective Dating*, đóng/mở bản ghi, không vi phạm ràng buộc chống chồng lấn).
  - Với logic phản ứng bằng Domain Event, xác nhận consumer đã xử lý (dùng `Awaitility.await()`); truy vấn cây tổ chức/phạm vi đọc thẳng Postgres nên dựng dữ liệu bằng `support.OrgFixtures` và kiểm ngay, không cần chờ.
  - Kiểm tra cả kịch bản lỗi: 400 Bad Request (thiếu/sai tham số), 401 Unauthorized (chưa đăng nhập), 403 Forbidden (thiếu permission), 404 Not Found (không tìm thấy ID).

## 10. Definition of done cho một thay đổi

1. **Có đầy đủ Test function** bao phủ cả Happy Path và Sad Path (xử lý lỗi).
2. `./mvnw clean verify` xanh 100% (bao gồm `ModularityTests` và Testcontainers integration tests).
3. Không có import xuyên `*.internal` của module khác.
4. Aggregate root mới extend `BaseEntity`; migration mới (không sửa migration cũ) nếu đổi schema.
5. Nếu thêm luồng cross-module: đi qua event, có test tích hợp kiểu `EmployeeAssignmentIntegrationTest` / `OrgUnitIntegrationTest` cho luồng đó.
6. Cập nhật `README.md` của module bị thay đổi (`vn/crewlink/{module}/README.md`) và README chính của repo nếu thêm module/đổi kiến trúc đáng chú ý.

## 11. Quy tắc định nghĩa & sử dụng Domain Events (ADR-006 Transactional Outbox)

- Xem tài liệu chi tiết tại: [docs/domain-events-guide.md](file:///Users/trungtin/StudySpace/SDH/crewlink/docs/domain-events-guide.md)
- **Vị trí**: Domain Event BẮT BUỘC nằm ở **root package của module phát sinh** (ví dụ: `vn.crewlink.organization.OrgUnitChanged`), TUYỆT ĐỐI không đặt trong `internal/`.
- **Cấu trúc**: Dùng Java `record`, không truyền JPA Entity, chỉ truyền primitive/UUID identifier & timestamp.
- **Publisher**: Inject `ApplicationEventPublisher`, method gọi `publishEvent` bắt buộc có `@Transactional`.
- **Subscriber**: Method xử lý event được đánh dấu bằng `@ApplicationModuleListener` (tương đương `@Async` + `@TransactionalEventListener(phase = AFTER_COMMIT)`).
- **Test**: Bắt buộc dùng `Awaitility.await().atMost(...)` để kiểm tra quá trình xử lý bất đồng bộ của consumer/downstream services.


