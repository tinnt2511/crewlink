# Thiết kế: Hồ sơ công ty và ủy quyền có văn bản

Trạng thái: **đề xuất, chưa triển khai**. Nguồn ý tưởng: khung 12 nhóm hồ sơ quản trị công ty TNHH hai thành viên trở lên. Giai đoạn 1 chỉ làm hai việc: (A) kho hồ sơ công ty có vòng đời và nhắc hạn, (B) ủy quyền phê duyệt phải kèm văn bản.

## 0. Phạm vi và quyết định cần chốt trước

| Câu hỏi | Gợi ý | Ảnh hưởng nếu đổi |
|---|---|---|
| Dùng cho công ty của mình hay bán cho khách? | Cho từng công ty (tenant) tự chỉnh bộ nhóm; có sẵn bộ mẫu 12 nhóm | Nếu chỉ nội bộ thì bỏ bảng nhóm, cứng 12 nhóm trong code |
| Làm cả 12 nhóm? | Không. Mẫu mặc định chứa 12 nhóm nhưng sản phẩm ưu tiên 06 (nhân sự), 07 (ủy quyền), 12 (biểu mẫu) | Các nhóm còn lại chỉ là thư mục trống, không có nghiệp vụ riêng |
| Ai được xem tài liệu? | Mặc định chỉ ADMIN và HR; từng nhóm có thể mở thêm vai trò | Cần mô hình quyền theo nhóm nếu mở rộng |

## 1. Module mới `document`

Module riêng, không nhét vào `storage` (storage chỉ giữ byte và metadata tệp) hay `contract` (hợp đồng lao động). Phụ thuộc: `storage` (lưu tệp), `iam` (phạm vi dữ liệu), `audit`, `platform`. Không phụ thuộc `employee` để tránh vòng; người phụ trách lưu `owner_user_id`.

### 1.1. Dữ liệu (migration `document`)

```
document_groups            -- nhóm/thư mục của từng công ty
  id, tenant_id, code, name, sort_order, parent_id NULL, archived bool

company_documents          -- một tài liệu logic (có nhiều phiên bản tệp)
  id, tenant_id, group_id, title, doc_type, owner_user_id,
  status        -- DRAFT | ACTIVE | EXPIRED | SUPERSEDED | ARCHIVED
  effective_from date, effective_to date NULL,
  supersedes_id uuid NULL,      -- tài liệu mới thay tài liệu cũ
  confidential bool, created_at, updated_at

company_document_files     -- phiên bản tệp
  id, document_id, file_id (stored_files.id), version_no, uploaded_by, uploaded_at
  UNIQUE (document_id, version_no)

document_reminders         -- tránh nhắc trùng
  document_id, days_before, sent_at, PRIMARY KEY (document_id, days_before)
```

Tệp lưu qua `StorageService.storeForRecord(..., ownerModule = "document", ownerRecordId = documentId, ...)` với `PRIVATE_SIGNED`; module `document` cài `RecordFilePolicy` để quyết định ai đọc/ghi. Cần thêm giá trị `COMPANY_DOCUMENT` vào `FileCategory` và vào ràng buộc `chk_stored_files_category` (migration của storage).

### 1.2. Vòng đời

```
DRAFT --kích hoạt--> ACTIVE --quá effective_to--> EXPIRED --tự động--> ARCHIVED
                       |                                        ^
                       +--tạo tài liệu thay thế--> SUPERSEDED --+
```

- Job hằng ngày: `ACTIVE` có `effective_to < hôm nay` chuyển `EXPIRED`; sau N ngày (cấu hình, mặc định 30) chuyển `ARCHIVED`.
- `SUPERSEDED` đặt khi tạo tài liệu mới có `supersedes_id`; tài liệu cũ vào Archive theo năm, không xóa.
- Mọi chuyển trạng thái ghi audit (`DOCUMENT_*`).

### 1.3. Nhắc hạn

Job hằng ngày tìm tài liệu `ACTIVE` có `effective_to` còn 60, 30, 7 ngày và gửi thông báo cho `owner_user_id` và HR qua module `notification` (đã có sẵn); `document_reminders` đảm bảo mỗi mốc chỉ nhắc một lần. Cần xác nhận cách gọi `notification` hiện nay (phát event hay gọi API) trước khi làm.

### 1.4. API (đề xuất)

| Method | Đường dẫn | Quyền |
|---|---|---|
| GET/POST | `/api/documents/tenants/{t}/groups` | đọc `DOCUMENT_READ`, ghi `DOCUMENT_MANAGE` |
| GET | `/api/documents/tenants/{t}/documents?groupId&status&expiringWithinDays` | `DOCUMENT_READ` |
| POST | `/api/documents/tenants/{t}/documents` | `DOCUMENT_MANAGE` |
| POST | `/api/documents/tenants/{t}/documents/{id}/files` | `DOCUMENT_MANAGE`, tải bản mới |
| POST | `/api/documents/tenants/{t}/documents/{id}/supersede` | `DOCUMENT_MANAGE` |
| GET | `/api/documents/tenants/{t}/documents/{id}/files/{fileId}/url` | `DOCUMENT_READ`, trả signed URL ngắn hạn |
| GET | `/api/documents/tenants/{t}/checklist` | `DOCUMENT_READ` (xem 3) |

Quyền mới: `DOCUMENT_READ`, `DOCUMENT_MANAGE` (gán ADMIN, HR), khai báo trong `DocumentPermissions` rồi `crew upgrade` (đã tự chạy khi deploy). Tài liệu `confidential` chỉ trả cho người có `DOCUMENT_MANAGE`.

### 1.5. Giao diện

- Trang **Hồ sơ công ty**: cây nhóm bên trái, bảng tài liệu bên phải (tên, loại, hiệu lực, người phụ trách, nhãn trạng thái). Bộ lọc "Sắp hết hạn (30 ngày)".
- Chi tiết tài liệu: các phiên bản tệp, lịch sử, nút "Thay thế bằng bản mới".
- Thẻ trên trang Tổng quan: số tài liệu sắp hết hạn.
- Wiki `wiki/documents.md` và mục menu theo quy ước hiện tại.

## 2. Ủy quyền phê duyệt phải có văn bản (module `workflow`)

Hiện `ApprovalDelegation` có người ủy quyền, người nhận, khoảng ngày, lý do. Thêm:

- Cho phép đính kèm giấy ủy quyền vào ủy quyền: tệp lưu qua `storeForRecord(ownerModule = "workflow_delegation", ownerRecordId = delegationId)`; `workflow` cài `RecordFilePolicy` (người ủy quyền, người nhận và HR đọc được).
- Thiết lập theo công ty `workflow.delegation.require_document` (mặc định `false`, để không phá luồng hiện có). Khi `true`, tạo ủy quyền mà chưa có tệp thì báo lỗi 409 rõ ràng.
- `DelegationResponse` thêm `documentFileId` (hoặc danh sách tệp) và cờ `hasDocument`.
- Ủy quyền đã hết hạn (`effectiveTo`) không còn hiệu lực khi chọn người duyệt (kiểm tra lại logic hiện có, không thêm cơ chế mới nếu đã đúng).
- Giao diện: ô tải tệp trong form ủy quyền; cột "Văn bản" trong danh sách; trong chuỗi người duyệt, hiện chú thích "duyệt thay theo ủy quyền, có văn bản".

Liên kết với module `document` (tùy chọn, giai đoạn 2): ủy quyền có thể trỏ tới một `company_documents` thuộc nhóm "Ủy quyền" thay vì tệp rời, để vừa có trong kho hồ sơ vừa có trong luồng duyệt.

## 3. Điểm đầy đủ hồ sơ (giai đoạn 2)

Mỗi nhóm có danh sách "tài liệu cần có" (ví dụ nhóm 01: Giấy chứng nhận ĐKDN, Điều lệ, Con dấu...). `checklist` so khớp với tài liệu `ACTIVE` trong nhóm và trả "đủ 38/52, thiếu 14". Cần thêm bảng `document_requirements(group_id, title, required)`; nên làm sau khi giai đoạn 1 chạy ổn và đã biết khách thật cần nhóm nào.

## 4. Thứ tự làm đề xuất

1. Module `document`: bảng, vòng đời, API đọc/ghi, tải tệp, signed URL, audit, test (kể cả `ModularityTests`).
2. Job chuyển trạng thái và nhắc hạn.
3. Giao diện trang Hồ sơ công ty + wiki.
4. Ủy quyền kèm văn bản (`workflow`).
5. Giai đoạn 2: checklist, liên kết ủy quyền với kho hồ sơ, đồ thị tác động.

## 5. Rủi ro

- **Dữ liệu nhạy cảm:** hồ sơ pháp lý chứa thông tin cổ đông, tài khoản ngân hàng; bắt buộc `PRIVATE_SIGNED`, kiểm quyền theo nhóm, ghi audit mọi lần tải.
- **Đổi `FileCategory`:** cần sửa ràng buộc CHECK trong DB storage; tránh trùng số migration với nhánh khác.
- **Phạm vi:** dễ phình thành hệ thống quản lý văn bản đầy đủ. Giữ giai đoạn 1 nhỏ như mô tả.
- **Nhắc hạn:** phụ thuộc cách module `notification` nhận yêu cầu; cần đọc kỹ trước khi cam kết ước lượng.
