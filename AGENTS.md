# AGENTS.md — Quy tắc cho AI coding agent trong repo CrewLink

Áp dụng cho mọi AI agent (Claude Code, Codex, Cursor...) khi đọc/sửa code
trong repo này. Đọc [README.md](README.md) trước để có bối cảnh đầy đủ
(kiến trúc, cây thư mục, trạng thái sprint) — file này chỉ nêu **luật bắt
buộc** và các bẫy đã biết, không lặp lại nội dung README.

## 1. Ranh giới module (quan trọng nhất)

CrewLink là modular monolith dùng **Spring Modulith**. Mỗi package con
trực tiếp của `vn.crewlink` (`shared`, `organization`, `employee`, `iam`,
`graph`) là một module.

- Package gốc của module = **API công khai** (class, record, event ở đó
  module khác được phép import).
- Package con `xxx.internal` = **chi tiết triển khai riêng**, tuyệt đối
  **không import từ module khác vào đây**, kể cả khi có vẻ tiện lợi.
- Giao tiếp chéo module **chỉ qua**: (a) class/record ở package gốc, hoặc
  (b) domain event + `ApplicationEventPublisher` / `@ApplicationModuleListener`
  (xem `EmployeeAssignmentChanged` → `EmployeeAssignmentProjector`).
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
  đọc-hiểu. Module ít file (`organization`, `employee`, `graph`, `shared`)
  cứ để phẳng — chia sớm là over-engineering. **Cái giá:** type dùng chéo
  sub-package trong cùng module (vd. `User` ở `iam.internal.user` được
  `AuthService` ở `iam.internal.auth` import) bắt buộc phải `public` —
  package-private không còn đủ giữa 2 sub-package khác nhau.

## 2. Entity & dữ liệu

- Mọi aggregate root **phải extend `vn.crewlink.shared.BaseEntity`**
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
- **Postgres là nguồn dữ liệu gốc.** Neo4j (`graph` module) chỉ là **read
  model đồng bộ một chiều** qua domain event (`@ApplicationModuleListener`,
  `MERGE` idempotent). Không bao giờ viết logic nghiệp vụ coi Neo4j là
  nguồn sự thật, không query ngược Neo4j → Postgres.
- Migration DB dùng **Flyway**, file `V{n}__mô_tả.sql` trong
  `src/main/resources/db/migration`. **Không sửa migration đã có** (đã
  chạy ở môi trường khác) — luôn thêm file version mới.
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

## 4. Bảo mật (IAM) — JWT + RBAC thật, chưa có scope enforcement

`iam.internal.security.SecurityConfig` (Sprint 1) yêu cầu JWT bearer token
hợp lệ cho mọi request trừ `/api/auth/**` và các path public liệt kê trong
`PUBLIC_PATHS`. Khi thêm endpoint mới:

- Mặc định endpoint mới **yêu cầu authentication** (không permit-all) —
  không cần làm gì thêm để có việc này, `anyRequest().authenticated()` đã
  bao trùm.
- Muốn giới hạn theo permission: thêm `@PreAuthorize("hasAuthority('CODE')")`
  trên method controller (xem `EmployeeAssignmentController.reassign`) và
  thêm permission code tương ứng vào migration seed
  (`V5__seed_iam_reference_data.sql` nếu là bản ghi tham chiếu chung, hoặc
  file `V{n}` mới nếu thêm permission mới — **không sửa V5 đã có**).
- **Chưa có scope enforcement** (self/org_unit/work_site/company theo
  ADR-004) — `@PreAuthorize` hiện chỉ kiểm tra "có permission hay không",
  không kiểm tra "được thao tác trên đối tượng này hay không". Đừng viết
  code giả định scope đã được lọc sẵn.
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
./mvnw clean verify        # test — tự bật Postgres+Neo4j qua Testcontainers, KHÔNG cần docker compose up trước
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

## 8. Definition of done cho một thay đổi

1. `./mvnw clean verify` xanh (bao gồm `ModularityTests`).
2. Không có import xuyên `*.internal` của module khác.
3. Aggregate root mới extend `BaseEntity`; migration mới (không sửa
   migration cũ) nếu đổi schema.
4. Nếu thêm luồng cross-module: đi qua event, có test tích hợp kiểu
   `EmployeeAssignmentIntegrationTest` (Testcontainers) cho luồng đó.
5. Cập nhật README (cây thư mục / trạng thái sprint) nếu thêm module
   hoặc đổi quyết định kiến trúc đáng chú ý.
