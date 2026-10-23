# Module `document` — Hồ sơ công ty

Kho hồ sơ quản trị của từng công ty (pháp lý, thành viên, ủy quyền, hợp đồng, tài chính, biểu mẫu...). Thiết kế: [docs/company-documents-design.md](../../../../../../docs/company-documents-design.md).

## Mô hình
- `document_groups`: nhóm hồ sơ theo công ty, có thể lồng nhau. `POST /groups/defaults` tạo bộ 12 nhóm mặc định (bỏ qua mã đã có, gọi lại an toàn); công ty tự thêm/đổi nhóm.
- `company_documents`: một tài liệu logic. Trạng thái `DRAFT → ACTIVE → EXPIRED → ARCHIVED`, hoặc `ACTIVE → SUPERSEDED → ARCHIVED` khi có bản thay thế. Cờ `confidential` giới hạn cho người có `DOCUMENT_MANAGE`.
- `company_document_files`: phiên bản tệp (`version_no` tăng dần). Tệp lưu qua `StorageService.storeForRecord` với `ownerModule = COMPANY_DOCUMENT`, luôn `PRIVATE_SIGNED`; quyền đọc/ghi do `DocumentRecordPolicy` quyết định.
- `document_reminders`: mỗi (tài liệu, mốc 7/30/60 ngày) chỉ nhắc một lần.

## API (`/api/documents/tenants/{t}`)
| Method | Đường dẫn | Quyền |
|---|---|---|
| GET / POST | `/groups` | `DOCUMENT_READ` / `DOCUMENT_MANAGE` |
| POST | `/groups/defaults` | `DOCUMENT_MANAGE` |
| GET | `/documents?groupId&status&expiringWithinDays` | `DOCUMENT_READ` (tài liệu mật chỉ hiện cho người có `DOCUMENT_MANAGE`) |
| GET | `/documents/{id}` | `DOCUMENT_READ`, kèm các phiên bản tệp |
| POST / PUT | `/documents`, `/documents/{id}` | `DOCUMENT_MANAGE`; không đổi nhóm sau khi tạo |
| POST | `/documents/{id}/files` (multipart `file`) | `DOCUMENT_MANAGE` |
| POST | `/documents/{id}/activate` | `DOCUMENT_MANAGE`; cần ≥ 1 tệp và ngày bắt đầu; nếu có `supersedesId` thì tài liệu cũ chuyển `SUPERSEDED` |
| POST | `/documents/{id}/supersede` | `DOCUMENT_MANAGE`; tạo bản nháp thay thế |
| GET | `/documents/{id}/files/{fileId}/url` | `DOCUMENT_READ`; URL ký 5 phút, ghi audit `DOWNLOADED` |

## Vòng đời và nhắc hạn
Job `06:30` mỗi ngày (giờ VN): `ACTIVE` quá `effective_to` → `EXPIRED`; `EXPIRED`/`SUPERSEDED` quá `document.archive.after_days` (mặc định 30) ngày → `ARCHIVED`; gửi thông báo `DOCUMENT_EXPIRING` cho người phụ trách và người có `DOCUMENT_MANAGE` khi còn ≤ 7, 30 hoặc 60 ngày (mốc nhỏ nhất còn bao trùm, mỗi mốc một lần).

## Migration
`V63__create_company_documents.sql` (module này) và `V64__seed_document_expiring_template.sql` (module notification). Kiểm tra trùng số với nhánh khác trước khi gộp.

## Giới hạn đã biết
- Mọi lần cấp URL tải qua API này đều ghi audit; tải trực tiếp qua `GET /api/storage/files/{fileId}` vẫn bị `DocumentRecordPolicy` chặn nhưng không ghi audit riêng của module này.
- Chưa có checklist "hồ sơ cần có" và chưa nối ủy quyền phê duyệt với tài liệu (giai đoạn sau).
- Test tích hợp với CSDL (migration, job SQL) chưa chạy trong môi trường không có Docker.
