# Platform (`vn.crewlink.platform`)

`platform` hợp nhất ba module trước đây: `shared`, `setting`, `upgrade`.
Đây là một module Spring Modulith, không phụ thuộc Java vào module nghiệp vụ.
Các module hiện có (theo thứ tự khởi tạo): xem `module-order.txt`.

## Thứ tự module (migration & seed)

`src/main/resources/vn/crewlink/platform/module-order.txt` là **nguồn duy nhất** cho thứ tự
khởi tạo module. Module đứng trước chạy trước; module phụ thuộc phải đứng sau module
nó tham chiếu.

- **Seed**: `ModularDatabaseSeederRunner` và `crew seed` chạy seeder theo thứ tự này;
  module chưa khai báo sẽ báo lỗi.
- **Migration**: Flyway sắp theo số version toàn cục (`crew migrate:create` tự tăng `V{n}`),
  nên migration của module phụ thuộc phải có version lớn hơn migration tạo bảng được tham chiếu.
  `MigrationOrderTest` kiểm tra điều này.
- **Thêm module mới**: thêm một dòng vào `module-order.txt` đúng vị trí
  (`crew` và test tự nhận). `ModuleOrderTest` báo nếu quên.

## Trách nhiệm và API

| Nhóm | Public API / thành phần chính |
|---|---|
| Hạ tầng chung | `BaseEntity`, `InvalidCredentialsException`, `RequiredModules`, `GlobalExceptionHandler` |
| Settings | `SettingKey`, `SettingPatch`, `SettingRegistry`, `SettingService`, `SettingScope`, `SettingType`, `SettingResponse`, `PlatformSettings` |
| Upgrade | `UpgradePatch`, `UpgradeTask`, `UpgradeService`, `SettingUpgradeService`, `UpgradeApplication` |
| Bootstrap DB | `DynamicFlywayMigrationConfig`, `ModularDatabaseSeederRunner`, `ModuleDependencyValidator` |
| Truy vết API | `RequestTracing`, `PlatformPermissions` (chi tiết: mục [Truy vết request API](#truy-vết-request-api-request-tracing)) |

Public API nằm ở package gốc `vn.crewlink.platform`. `platform.internal` chứa
controller, service triển khai, entity/repository và cache settings; module
khác không được import. Module có `allowedDependencies` phải khai báo
`platform` để dùng API. Module platform không mở toàn bộ internal như shared cũ.

IAM giữ `PermissionDefinition`, `PermissionPatch`, `PermissionUpgradeService`.
`PermissionPatch` kế thừa marker `UpgradePatch`; `PermissionUpgradeService`
triển khai `UpgradeTask`. Platform chỉ biết các interface này, tránh vòng
phụ thuộc khi IAM cũng dùng `BaseEntity` từ platform.

## Luồng upgrade

```bash
./crew upgrade
# Entry point: vn.crewlink.platform.UpgradeApplication
```

CLI dùng context riêng chỉ kết nối PostgreSQL. Sau Flyway, nó khám phá các
`UpgradePatch` và `UpgradeTask`, gọi tác vụ theo tên trong một transaction
chung có advisory lock. `Result.counts()` trả số khai báo đã xử lý theo tên
tác vụ (`permissions`, `settings`). Tên tác vụ trùng bị từ chối trước khi ghi.

Không thay đổi REST API `/api/settings/me`, `/api/settings/tenant`, cơ chế
JWT/RBAC, các mã permission/setting hoặc giá trị tenant/user đang sử dụng.
Platform không phát domain event và không có projector Neo4j riêng.

## Schema và tương thích DB cũ

- V3 (outbox), V8 (tenant/user settings), V10 (setting definitions) chuyển
  nguyên nội dung sang `resources/vn/crewlink/platform/db/migration`.
  Tên/version/checksum được giữ nguyên, Flyway không chạy lại migration cũ.
- V12 chuyển `module_name` từ shared/setting/upgrade sang platform trong
  catalog settings/permissions. Không đổi code, UUID, role grants hoặc override.
- `PlatformSettings` sở hữu bốn tùy chọn theme, locale, email và push.
  Employee/Organization tiếp tục sở hữu các settings nghiệp vụ của mình.
- Với DB cũ: chạy `crew upgrade` trước khi khởi động bản app mới. Không reset
  DB hoặc sửa thủ công lịch sử Flyway. Đây là thay đổi Java package; module
  mở rộng phải sửa import cũ sang `vn.crewlink.platform` và biên dịch lại.

## Tài liệu chi tiết

- [Khai báo permissions/settings và chính sách upgrade](upgrade.md)
- [Settings: danh mục, REST, DB và fallback](setting.md)
- [Base entity, migration, lỗi và module dependencies](shared.md)

## Kiểm thử

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
./mvnw clean verify
```

Các test ở `src/test/java/vn/crewlink/platform`: settings REST với JWT,
registry, upgrade CLI độc lập, rollback/idempotency, tác vụ upgrade qua SPI,
nâng cấp catalog legacy và giữ checksum/override. `ModularityTests` kiểm tra
không phát sinh dependency cycle hoặc import vào internal của module khác.


## Lỗi nghiệp vụ dùng chung

`GlobalExceptionHandler` ánh xạ IllegalArgumentException thành 400,
NoSuchElementException thành 404 và DataIntegrityViolationException thành 409.
Lỗi ràng buộc DB trả thông báo chung, không trả tên bảng/SQL hoặc dữ liệu nhạy cảm.
Các endpoint được kiểm thử qua JWT thật trong `CoreIssuesIntegrationTest`.
Migration integration test so sánh checksum của V1–V11 theo version thay vì
coi V12 luôn là migration cuối, cho phép thêm migration module mới mà vẫn bảo vệ lịch sử.

### Lỗi xung đột quy tắc nghiệp vụ

`BusinessConflictException` dùng khi dữ liệu đầu vào hợp lệ nhưng thao tác
xung đột trạng thái hiện có (ví dụ không thể hủy tài khoản nhận lương chính
khi còn tài khoản khác). `GlobalExceptionHandler` trả `ProblemDetail` HTTP
409 với thông điệp nghiệp vụ, bên cạnh handler 409 cho ràng buộc DB.

## Truy vết request API (Request Tracing)

Mục tiêu: khi client gọi API gặp lỗi/chậm, chỉ cần một mã `traceId` là tra
được request đó trong log ứng dụng và trong DB (ai gọi, path nào, status,
mất bao lâu).

### Luồng xử lý

| Thành phần (`platform.internal.trace`) | Vai trò |
|---|---|
| `RequestTraceFilter` (order `HIGHEST_PRECEDENCE + 10`, trước Spring Security) | Chỉ áp dụng cho `/api/**`. Nhận header `X-Request-Id` nếu hợp lệ (`[A-Za-z0-9._:-]{8,64}`), ngược lại sinh UUID 32 ký tự hex. Đặt MDC `traceId`, trả header `X-Request-Id`, đo thời gian, ghi 1 dòng access log (logger `vn.crewlink.platform.trace.access`) và đẩy bản ghi sang `ApiTraceRecorder`. |
| `TraceUserCaptureFilter` (order `0`, sau Spring Security) | Chụp `Authentication#getName()` (= JWT subject = user id) vào request attribute — filter ngoài cùng không thấy `SecurityContext` vì nó đã bị xoá khi chain trả về. |
| `ApiTraceRecorder` | Lưu `api_request_logs` **bất đồng bộ** trên virtual thread, tối đa `max-pending` bản ghi chờ; vượt trần thì bỏ trace (log WARN) để không ảnh hưởng API chính. |
| `ApiTraceRetentionJob` | Cron `crewlink.trace.cleanup-cron` (mặc định 02:30 hằng ngày, giờ VN) xoá bản ghi cũ hơn `retention`. |
| `GlobalExceptionHandler` | `ProblemDetail` lỗi có thêm property `traceId`. |

Invariant:
- Request bị Security từ chối (401) vẫn có header `X-Request-Id` và được ghi (user rỗng).
- **Không** lưu/log query string, header `Authorization`, body — chỉ metadata.
- Trace ID client gửi lên không hợp lệ bị thay thế (chống log injection).
- `logging.pattern.correlation: "[%X{traceId:-}] "` → mọi dòng log trong request mang trace ID.

### Public API

- `RequestTracing.HEADER` = `X-Request-Id`, `RequestTracing.MDC_KEY` = `traceId`,
  `RequestTracing.PROBLEM_PROPERTY` = `traceId`, `RequestTracing.currentTraceId()`
  — module khác dùng khi cần gắn trace ID (vd. handler lỗi riêng, webhook outbound).
- `PlatformPermissions.API_TRACE_READ`. Vì platform không được phụ thuộc iam,
  permission được đăng ký bởi `iam.internal.security.PlatformPermissionPatch`
  (module owner `platform`, role `ADMIN`) — chạy `crew upgrade` để seed vào catalog.

### Database — `V32__create_api_request_logs.sql`

Bảng `api_request_logs`: `id`, `trace_id`, `http_method`, `path` (≤500, không
query string), `status`, `duration_ms`, `user_id` (không FK — log giữ cả khi user
bị xoá, platform không phụ thuộc iam), `client_ip`, `user_agent` (≤255),
`occurred_at`, `created_at`, `updated_at`. Index: `occurred_at DESC`, `trace_id`,
`(user_id, occurred_at DESC)`.

### REST API

`GET /api/platform/traces` — quyền `API_TRACE_READ`.

| Query param | Ý nghĩa |
|---|---|
| `traceId` | Khớp chính xác |
| `userId` | UUID user |
| `method` | `GET/POST/PUT/PATCH/DELETE/HEAD/OPTIONS` (không phân biệt hoa thường) |
| `path` | Lọc theo tiền tố path (`starts_with`, không hỗ trợ wildcard) |
| `minStatus`, `maxStatus` | Khoảng HTTP status (vd. `minStatus=500` để xem lỗi server) |
| `from`, `to` | ISO-8601 instant, `[from, to)` |
| `page` (mặc định 0), `size` (mặc định 50, tối đa 200) | Phân trang, sắp xếp `occurred_at DESC` |

Response: `{ items: [{ id, traceId, method, path, status, durationMs, userId, clientIp, userAgent, occurredAt }], total, page, size }`.
Lỗi: 400 (page/size/method/khoảng status/thời gian sai, UUID sai định dạng), 401, 403.

### Cấu hình (`crewlink.trace.*`)

| Key | Env | Mặc định |
|---|---|---|
| `enabled` | `CREWLINK_TRACE_ENABLED` | `true` |
| `persist` | `CREWLINK_TRACE_PERSIST` | `true` (tắt thì chỉ còn header + access log) |
| `retention` | `CREWLINK_TRACE_RETENTION` | `P30D` |
| `max-pending` | `CREWLINK_TRACE_MAX_PENDING` | `1000` |
| `cleanup-cron` | — | `0 30 2 * * *` |

### Test

`ApiTraceIntegrationTest`: echo/sinh trace ID, chặn trace ID không an toàn,
lưu DB kèm user và không lưu query string, request 401 vẫn được ghi, path
ngoài `/api` không bị trace, tìm kiếm + 401/403/400, `traceId` trong
`ProblemDetail`, job retention.


## Job định kỳ và lịch sử chạy (`platform.internal.jobs`)

Mọi method `@Scheduled` được ghi lại tự động, không phải sửa từng job: `JobObservationConfig` (`SchedulingConfigurer`) gắn `JobRunRecorder` (`ObservationHandler<ScheduledTaskObservationContext>` của Micrometer/Spring Scheduling) vào bộ lập lịch, nên không cần AOP.
- **Khóa job** = `TênClass.tênPhươngThức` (vd. `FraudDetectionService.nightly`). Danh mục lấy trực tiếp từ `ScheduledTaskHolder` (`JobRegistry`), luôn khớp code đang chạy: kiểu (CRON/FIXED_DELAY/FIXED_RATE), biểu thức, lần chạy tới.
- **Bảng** `scheduled_job_runs` (`V77`): trạng thái `RUNNING/SUCCESS/FAILED/INTERRUPTED`, `started_at`, `finished_at`, `duration_ms`, `error_message` (rút gọn 1000 ký tự, không stack trace), `node` (hostname). Khởi động lại thì các dòng `RUNNING` của máy này thành `INTERRUPTED`.
- **Job chạy dày** (khoảng cách < 5 phút, như retry thông báo, webhook, nhắc sự kiện) chỉ ghi dòng DB cho lần **lỗi**; lần thành công chỉ đếm trong bộ nhớ (`runsSinceStart`, lần chạy gần nhất), để bảng không phình hàng chục nghìn dòng mỗi ngày. Danh sách job cờ `recordsEveryRun` cho biết job thuộc loại nào.
- Ghi lịch sử lỗi không bao giờ làm hỏng job (lỗi DB chỉ được log). Job thường log INFO khi xong, mọi job log ERROR khi lỗi.
- **Dọn**: `JobRunRetentionJob` 02:40 xóa dòng cũ hơn `crewlink.jobs.retention` (mặc định `P90D`, `crewlink.jobs.cleanup-cron`).
- **Giới hạn**: chưa có khóa phân tán, nếu chạy nhiều instance thì mỗi instance chạy job riêng (cột `node` giúp nhận ra); chưa có nút "chạy ngay" cho job chung, chỉ xem.

| Method | Path | Quyền |
|---|---|---|
| GET | `/api/platform/jobs` → `{registered, runningNow, failedLastRun, jobs[]}` (lịch, lần chạy tới, lần chạy gần nhất, số lần chạy/lỗi 24 giờ và từ lúc khởi động) | `JOB_READ` (ADMIN) |
| GET | `/api/platform/jobs/runs?jobKey&status&from&to&page&size` (size ≤ 200, mới nhất trước) | `JOB_READ` |

Test: `JobRunRecorderTest` (không cần Docker: thành công, lỗi, job chạy dày, lỗi DB không phá job) và `JobHistoryIntegrationTest`.
