# Contract — HR-08, HR-09, HR-10

Module `vn.crewlink.contract` giữ mẫu hợp đồng, phụ lục và bản hợp đồng đã
sinh. PostgreSQL là nguồn sự thật; tệp DOCX thuộc Storage. `V25` tạo
`contract_templates`, `contract_documents`, `contract_expiry_alerts`.
Các aggregate root kế thừa `BaseEntity` với UUIDv7. Mẫu được version hóa
theo `(tenant, code)`; sửa nội dung là tạo version mới, bản hợp đồng cũ luôn
tham chiếu version đã dùng. Mẫu hiện là văn bản nhiều dòng với các biến
`${employeeName}`, `${employeeCode}`, `${tenantName}`, `${effectiveFrom}`,
`${effectiveTo}`, `${today}`; biến ngoài danh sách bị từ chối. Sinh DOCX bằng
Apache POI, lưu `PRIVATE_SIGNED`, gắn cố định vào record `CONTRACT` qua
`StorageService.bind`. Không hiển thị signed URL trong metadata. Phụ lục
chỉ được tạo cho hợp đồng **đã ký** cùng nhân viên và tenant.

`ContractRecordPolicy` triển khai public `RecordFilePolicy` của Storage:
ADMIN/HR có COMPANY grant `CONTRACT_READ`/`CONTRACT_WRITE` theo tenant;
nhân viên có SELF grant `CONTRACT_READ` được xem bản của mình. Quyền xem
file đòi thêm `STORAGE_READ`; thao tác tạo/gắn đòi `STORAGE_WRITE`. Không
phụ thuộc package `storage.internal` hoặc `employee.internal`.

| Method | Path (`/api/contracts/tenants/{tenantId}`) | Quyền | Kết quả |
|---|---|---|---|
| GET/POST | `/templates` | `CONTRACT_READ` / `CONTRACT_WRITE` + COMPANY | Danh sách/tạo version mẫu. |
| POST | `/templates/parse` | `CONTRACT_WRITE` + COMPANY | Trích xuất text từ DOCX/PDF (tối đa 10 MB; không OCR PDF scan). |
| GET/POST | `/documents` | `CONTRACT_READ` / `CONTRACT_WRITE` | Danh sách theo employeeId/tạo DOCX. |
| GET | `/documents/{id}` | `CONTRACT_READ` + đúng tenant/SELF | Chi tiết hợp đồng. |
| GET | `/expiry-alerts` | `CONTRACT_READ` + COMPANY | Danh sách cảnh báo gia hạn. |
| POST | `/documents/{id}/signature-requests` | `CONTRACT_WRITE` + `SIGNATURE_REQUEST` | Bắt đầu ký qua CA adapter. |

`contract.expiry.warning_days` là setting tenant (mặc định 30, cho phép
0–3650 ngày). Job 06:00 Asia/Ho_Chi_Minh quét hợp đồng `SIGNED` sắp hết
hạn, tạo cảnh báo một lần cho mỗi `(contract_id,due_on)`. Không gửi email
chưa được cấu hình; API cung cấp cảnh báo trong hệ thống. Chạy `./crew
upgrade` để đồng bộ setting/quyền. Hợp đồng DRAFT chỉ sang SIGNED sau
`SignatureFinished` xác thực bởi adapter nhà cung cấp; không có nút đánh
dấu đã ký thủ công. `ContractIntegrationTest` dùng JWT thật, PostgreSQL,
Storage và đọc lại DOCX để xác minh văn bản. Chạy `./mvnw clean verify` để
kiểm tra `ModularityTests`.
