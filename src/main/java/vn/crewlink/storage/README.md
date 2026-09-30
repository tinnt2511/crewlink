# Module: Storage & Media (`vn.crewlink.storage`)

## I. Giới Thiệu & Bối Cảnh Nghiệp Vụ
Module **Storage & Media** chịu trách nhiệm quản lý toàn bộ tệp tin tải lên, hình ảnh, tài liệu và video trong hệ thống CrewLink:
- **Pluggable Storage Strategy**: Mặc định lưu trữ trên ổ đĩa máy chủ (**Local Storage** `./uploads/tenants/...`), có thể bật **S3 / MinIO / SeaweedFS** thông qua biến môi trường `crewlink.storage.type=s3`.
- **Cô lập dữ liệu đa doanh nghiệp (Multi-tenant Isolation)**: Mọi tệp tin đều được định danh theo đường dẫn `tenants/{tenantId}/{category}/{yyyy}/{MM}/{uuid}_{safe_filename}`.
- **Bảo mật tệp tin đa cấp**:
  - `PUBLIC_READ`: Avatar, Logo công ty, hình ảnh công khai.
  - `PROTECTED`: Tệp tin nội bộ cần xác thực và có quyền `STORAGE_READ`.
  - `PRIVATE_SIGNED`: Hợp đồng lao động, bảng lương, CCCD/CMND — chỉ truy cập được qua URL có chữ ký điện tử HMAC-SHA256 kèm thời hạn sống (TTL).
- **Phân quyền RBAC (Role-Based Access Control)**:
  - `STORAGE_READ`: Xem tệp tin nội bộ `PROTECTED`, sinh link Signed URL.
  - `STORAGE_WRITE`: Tải lên (`upload`) và xoá (`delete`) tệp tin.
- **Xử lý Media tự động**:
  - `MagicByteValidator`: Đọc header byte của file để xác thực MIME type thực tế, chống tấn công giả mạo đuôi tệp tin.
  - `ImageCompressor`: Tự động nén ảnh tối ưu dung lượng và sinh ảnh thu nhỏ (Thumbnail 150x150).

---

## II. Public API (`vn.crewlink.storage`)

Các module khác (Employee, Organization, Attendance...) chỉ giao tiếp với module Storage thông qua interface public:

### 1. `StorageService.java`:
```java
// Lưu trữ file từ InputStream
StoredFileResponse store(UUID tenantId, String filename, String contentType, InputStream inputStream, long sizeBytes, FileCategory category, FileAccessType accessType, UUID uploadedBy);

// Đọc file dạng Spring Resource
Resource loadAsResource(UUID fileId);
Resource loadThumbnailAsResource(UUID fileId);

// Sinh link tải có chữ ký bảo mật
String generateSignedUrl(UUID fileId, Duration ttl);
boolean verifySignedUrl(UUID fileId, long expiresAt, String signature);

// Xóa file
void delete(UUID fileId);
```

### 2. DTO & Enums:
- `StoredFileResponse`: Record chứa metadata `id`, `filename`, `contentType`, `sizeBytes`, `url`, `thumbnailUrl`...
- `FileAccessType`: `PUBLIC_READ`, `PROTECTED`, `PRIVATE_SIGNED`.
- `FileCategory`: `AVATAR`, `DOCUMENT`, `CONTRACT`, `ID_CARD`, `MEDIA_IMAGE`, `MEDIA_VIDEO`.

---

## III. Cơ Sở Dữ Liệu & Migration

- Migrations:
  - `vn/crewlink/storage/db/migration/V7__create_storage_schema.sql` (Tạo bảng `stored_files`)
  - `vn/crewlink/storage/db/migration/V9__seed_storage_permissions.sql` (Seed permissions `STORAGE_READ`, `STORAGE_WRITE`)
- Bảng chính: `stored_files`
  - `id` (UUIDv7 - PK)
  - `tenant_id` (UUID)
  - `object_key` (VARCHAR - UNIQUE)
  - `filename` (VARCHAR)
  - `content_type` (VARCHAR)
  - `size_bytes` (BIGINT)
  - `access_type` (VARCHAR)
  - `category` (VARCHAR)
  - `thumbnail_key` (VARCHAR)
  - `storage_type` (VARCHAR: `LOCAL` / `S3`)
  - `status` (VARCHAR: `AVAILABLE`, `DELETED`)

---

## IV. REST API Endpoints

| Method | Endpoint | Quyền hạn | Mô tả |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/storage/files/upload` | `hasAuthority('STORAGE_WRITE')` | Tải lên tệp tin dạng `multipart/form-data` |
| `GET` | `/api/storage/files/public/{fileId}` | Public | Xem tệp tin `PUBLIC_READ` (chặn `PROTECTED` & `PRIVATE_SIGNED`) |
| `GET` | `/api/storage/files/public/{fileId}/thumbnail` | Public | Xem ảnh thu nhỏ của tệp tin `PUBLIC_READ` |
| `GET` | `/api/storage/files/{fileId}` | `hasAuthority('STORAGE_READ')` | Xem tệp tin nội bộ `PROTECTED` (yêu cầu đăng nhập) |
| `GET` | `/api/storage/files/signed/{fileId}?expires=...&signature=...` | Public (kèm chữ ký HMAC) | Xem/tải tài liệu bảo mật `PRIVATE_SIGNED` |
| `GET` | `/api/storage/files/{fileId}/signed-url` | `hasAuthority('STORAGE_READ')` | Sinh link có chữ ký HMAC bảo mật với TTL |
| `DELETE` | `/api/storage/files/{fileId}` | `hasAuthority('STORAGE_WRITE')` | Xóa tệp tin khỏi hệ thống |

---

## V. Kiểm Thử Tự Động (Integration Testing)

Kiểm thử toàn diện tại `vn.crewlink.storage.StorageIntegrationTest`:
- `testUploadPublicImageGeneratesThumbnailAndAllowsPublicViewing`: Tải ảnh $\to$ sinh thumbnail $\to$ xem công khai không cần token.
- `testUploadPrivateFileRequiresSignedUrl`: Tải tài liệu bảo mật $\to$ chặn truy cập public 403 $\to$ cấp signed URL có chữ ký HMAC thành công $\to$ chặn chữ ký giả mạo 403.
- `testProtectedFileBlockedFromPublicEndpointAndAllowedForAuthenticatedUser`: Tệp tin `PROTECTED` bị chặn ở public endpoint (403), chỉ người dùng có `STORAGE_READ` xem được ở protected endpoint.
- `testPrivateImageThumbnailBlockedFromPublicEndpoint`: Thumbnail của file `PRIVATE_SIGNED` bị chặn khi truy cập qua public endpoint không có chữ ký.
- `testUserWithoutStorageWriteCannotUploadOrDelete`: Người dùng không có quyền `STORAGE_WRITE` bị từ chối 403 khi tải lên hoặc xoá tệp tin.
- `testDeleteStoredFile`: Xóa tệp tin và xác nhận không còn tồn tại.

## Khai báo permissions/settings của module

`StoragePermissions` là các class khai báo thuộc module này. Thêm định nghĩa
vào danh sách trả về của patch rồi chạy `./crew upgrade` để đồng bộ DB.
Xem [hướng dẫn và chính sách upgrade](../platform/upgrade.md).

## Phụ thuộc Platform

API dùng chung/settings/upgrade thuộc `vn.crewlink.platform`, thay cho các
package shared/setting/upgrade trước đây. Xem [Platform](../platform/README.md).
