# CrewLink — Sửa lỗi bảo mật module Storage

## Bối cảnh
Dự án CrewLink (Spring Boot modular monolith, Spring Modulith) tại
`/Users/trungtin/StudySpace/SDH/crewlink`. Module `storage`
(`src/main/java/vn/crewlink/storage/`) quản lý upload/xem/xoá tệp tin, có 3
mức truy cập (`FileAccessType`): `PUBLIC_READ`, `PROTECTED` (yêu cầu đăng
nhập), `PRIVATE_SIGNED` (chỉ xem qua signed URL HMAC có hạn). Code review vừa
phát hiện 3 lỗi kiểm soát truy cập nghiêm trọng (broken access control) trong
module này, cần sửa trước khi merge.

Các module khác trong repo (Tenant/OrgUnit/WorkSite/Employee) đều gắn
`@PreAuthorize("hasAuthority('CODE')")` trên mọi endpoint ghi/đọc nhạy cảm —
storage là module DUY NHẤT thiếu hoàn toàn cơ chế này, nên hãy theo đúng
pattern đã có (xem `TenantController.java`, `WorkSiteController.java` làm
mẫu) khi sửa.

## Lỗi 1 (Critical) — Thumbnail endpoint không kiểm tra access type

**File:** `src/main/java/vn/crewlink/storage/internal/controller/StorageController.java`
**Method:** `viewThumbnail(@PathVariable UUID fileId)`

Hiện tại:
```java
@GetMapping("/public/{fileId}/thumbnail")
public ResponseEntity<Resource> viewThumbnail(@PathVariable UUID fileId) {
    StoredFileResponse metadata = storageService.getFile(fileId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));

    Resource resource = storageService.loadThumbnailAsResource(fileId);
    return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_TYPE, "image/jpeg")
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"thumb_" + metadata.filename() + "\"")
            .body(resource);
}
```

**Vấn đề:** Method này KHÔNG kiểm tra `metadata.accessType()` chút nào —
khác với `viewPublic` (method ngay phía trên) đã có check chặn
`PRIVATE_SIGNED`. Endpoint này nằm trong `PUBLIC_PATHS` của
`SecurityConfig.java` (`/api/storage/files/public/**`) nên không cần đăng
nhập. Hệ quả: thumbnail của file `PRIVATE_SIGNED` (ảnh CCCD, hợp đồng...)
lấy được công khai không cần auth, không cần chữ ký.

**Cách sửa:** Copy đúng logic chặn từ `viewPublic` sang `viewThumbnail`:
```java
if (metadata.accessType() == FileAccessType.PRIVATE_SIGNED) {
    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This file is private. Please use a signed URL.");
}
```
Đặt ngay sau dòng lấy `metadata`, trước khi gọi `loadThumbnailAsResource`.

## Lỗi 2 (Critical) — `/public/{fileId}` phục vụ luôn cả file PROTECTED

**File:** cùng file trên, method `viewPublic`

Hiện tại chỉ chặn `PRIVATE_SIGNED`:
```java
if (metadata.accessType() == FileAccessType.PRIVATE_SIGNED) {
    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This file is private. Please use a signed URL.");
}
```

**Vấn đề:** `FileAccessType.PROTECTED` có nghĩa "yêu cầu đăng nhập mới xem
được" (xem javadoc trong `FileAccessType.java`), nhưng endpoint `/public/**`
lại nằm trong `PUBLIC_PATHS` (không cần JWT) và code chỉ loại trừ
`PRIVATE_SIGNED` — nghĩa là file `PROTECTED` bị phục vụ y hệt `PUBLIC_READ`.

**Cách sửa (2 việc, làm cả 2):**
1. Đổi điều kiện chặn thành chặn cả `PROTECTED` lẫn `PRIVATE_SIGNED`:
   ```java
   if (metadata.accessType() != FileAccessType.PUBLIC_READ) {
       throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This file requires authentication or a signed URL.");
   }
   ```
2. Thêm một endpoint MỚI (không nằm trong `PUBLIC_PATHS`, ví dụ
   `GET /api/storage/files/{fileId}` — yêu cầu JWT hợp lệ vì không match
   `PUBLIC_PATHS`) để phục vụ đúng file `PROTECTED` cho user đã đăng nhập.
   Có thể tái dùng gần như toàn bộ logic của `viewPublic` nhưng bỏ nhánh
   chặn `PROTECTED` (chỉ chặn `PRIVATE_SIGNED`) vì endpoint này tự thân đã
   yêu cầu authenticated.

## Lỗi 3 (Critical) — `upload`, `delete`, `getSignedUrl` không có `@PreAuthorize`

**File:** cùng file trên

**Vấn đề:** 3 method `upload(...)`, `delete(@PathVariable UUID fileId)`,
`getSignedUrl(...)` không có annotation `@PreAuthorize` nào. Vì các path này
không khớp `PUBLIC_PATHS`, chúng chỉ cần "đã đăng nhập" (JWT hợp lệ) —
KHÔNG kiểm tra role/permission gì thêm. Bất kỳ user nào (kể cả role
EMPLOYEE) upload được file gán `tenantId` tuỳ ý, xoá được file bất kỳ theo
UUID, và sinh được signed URL cho file private của người khác/tenant khác.

**Cách sửa:**

1. Thêm permission code mới. Tạo migration mới
   (dùng `./crew migrate:create storage seed_storage_permissions` hoặc tạo
   tay file `src/main/resources/vn/crewlink/storage/db/migration/V9__seed_storage_permissions.sql`
   — kiểm tra version kế tiếp thực tế lúc sửa, đang là V9 sau
   `setting` V8):
   ```sql
   INSERT INTO permissions (id, code, name) VALUES
       ('00000000-0000-0000-0002-000000000009', 'STORAGE_READ', 'Xem tệp tin lưu trữ'),
       ('00000000-0000-0000-0002-000000000010', 'STORAGE_WRITE', 'Tải lên / xoá tệp tin lưu trữ')
   ON CONFLICT (id) DO NOTHING;

   -- ADMIN & HR: full quyền storage
   INSERT INTO role_permissions (role_id, permission_id) VALUES
       ('00000000-0000-0000-0001-000000000001', '00000000-0000-0000-0002-000000000009'),
       ('00000000-0000-0000-0001-000000000001', '00000000-0000-0000-0002-000000000010'),
       ('00000000-0000-0000-0001-000000000002', '00000000-0000-0000-0002-000000000009'),
       ('00000000-0000-0000-0001-000000000002', '00000000-0000-0000-0002-000000000010')
   ON CONFLICT DO NOTHING;

   -- MANAGER & EMPLOYEE: chỉ đọc (điều chỉnh nếu nghiệp vụ cần khác)
   INSERT INTO role_permissions (role_id, permission_id) VALUES
       ('00000000-0000-0000-0001-000000000003', '00000000-0000-0000-0002-000000000009'),
       ('00000000-0000-0000-0001-000000000004', '00000000-0000-0000-0002-000000000009')
   ON CONFLICT DO NOTHING;
   ```
   Không sửa `V6__seed_org_and_employee_permissions.sql` đã có — luôn tạo
   file version mới (xem AGENTS.md mục 2).

2. Gắn `@PreAuthorize` vào controller, theo đúng pattern các module khác:
   ```java
   @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
   @ResponseStatus(HttpStatus.CREATED)
   @PreAuthorize("hasAuthority('STORAGE_WRITE')")
   public StoredFileResponse upload(...) { ... }

   @DeleteMapping("/{fileId}")
   @ResponseStatus(HttpStatus.NO_CONTENT)
   @PreAuthorize("hasAuthority('STORAGE_WRITE')")
   public void delete(@PathVariable UUID fileId) { ... }

   @GetMapping("/{fileId}/signed-url")
   @PreAuthorize("hasAuthority('STORAGE_READ')")
   public Map<String, Object> getSignedUrl(...) { ... }
   ```

## Việc bổ sung (nên làm cùng, không bắt buộc để pass review nhưng nên có)

- **Chưa có tenant-scoping**: `delete`/`getSignedUrl` không kiểm tra
  `file.getTenantId()` có khớp tenant của người gọi hay không — bất kỳ user
  có `STORAGE_WRITE`/`STORAGE_READ` đều thao tác được file của tenant khác
  (IDOR theo UUID). Đây là gap chung đã ghi nhận ở ADR-004 (chưa có scope
  enforcement) cho toàn hệ thống, không bắt buộc sửa ngay, nhưng nên ghi
  TODO rõ trong code nếu không sửa lần này.
- **`MagicByteValidator.detectContentType`** chỉ dùng để gắn nhãn content
  type, KHÔNG reject file nguy hiểm (vd `.html`/`.svg` chứa script) — nên
  thêm allowlist các content-type được phép lưu, reject hoặc ép về
  `application/octet-stream` + `Content-Disposition: attachment` (thay vì
  `inline`) khi không nhận diện được định dạng an toàn.

## Test cần thêm (bắt buộc theo AGENTS.md mục 9)

Mở rộng `src/test/java/vn/crewlink/storage/StorageIntegrationTest.java`
(hiện chỉ test `PUBLIC_READ` và `PRIVATE_SIGNED`, thiếu hoàn toàn
`PROTECTED` và thiếu test phân quyền):

1. Upload file `accessType=PROTECTED` → gọi `/api/storage/files/public/{id}`
   không kèm JWT → phải trả **403** (hiện tại đang trả 200 — đây chính là
   bug cần fix).
2. Upload file `accessType=PRIVATE_SIGNED` → gọi
   `/api/storage/files/public/{id}/thumbnail` không kèm JWT → phải trả
   **403** (hiện tại đang trả 200 — bug cần fix).
3. Gọi `POST /api/storage/files/upload` với JWT của user KHÔNG có
   `STORAGE_WRITE` (ví dụ seed role EMPLOYEE) → phải trả **403**.
4. Gọi `DELETE /api/storage/files/{id}` với JWT của user KHÔNG có
   `STORAGE_WRITE` → phải trả **403**.
5. Gọi các endpoint trên với JWT hợp lệ có đủ quyền → vẫn phải trả về đúng
   như hành vi cũ (không phá test hiện có).

## Definition of Done
1. `export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home`
   rồi `./mvnw clean verify` xanh 100% (bao gồm `ModularityTests` và toàn bộ
   integration test, kể cả test mới thêm ở trên).
2. Không sửa migration `V1`-`V8` đã có — chỉ thêm file `V9__...` mới.
3. `@PreAuthorize` áp dụng đúng cho `upload`/`delete`/`getSignedUrl`.
4. `viewPublic` và `viewThumbnail` đều chặn đúng theo `accessType`.
5. Cập nhật `src/main/java/vn/crewlink/storage/README.md` (nếu có) ghi lại
   permission code mới `STORAGE_READ`/`STORAGE_WRITE`.
