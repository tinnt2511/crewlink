# Signature — CO-26, HR-10

Module `vn.crewlink.signature` giữ yêu cầu ký số và điểm nối nhà cung cấp CA.
`V26__create_signature_requests.sql` tạo `signature_requests` với UUIDv7,
tenant, loại/ID tài liệu, người ký, file nguồn/file đã ký, SHA-256 của mỗi
file, mã giao dịch CA và trạng thái. Chỉ một yêu cầu `PENDING` cho một tài
liệu tại một thời điểm. PostgreSQL giữ metadata; Storage giữ bytes.

Public `SignatureGateway.request(...)` chỉ được module sở hữu tài liệu gọi
sau khi xác thực record. `SignatureAdapter` là SPI: `start` gửi tài liệu tới
CA, `pollVerified` **phải xác minh** phản hồi/chuỗi tin cậy/chữ ký theo giao
thức nhà cung cấp trước khi trả PDF. Core kiểm tra PDF magic, giới hạn 20 MB,
lưu SHA-256 và file `PRIVATE_SIGNED`, rồi phát `SignatureFinished` record ở
root package trong transaction. `ContractService` nhận event qua
`@ApplicationModuleListener`, gắn file đã ký và đổi trạng thái sang SIGNED;
không có endpoint tự đánh dấu đã ký.

**Chưa có adapter CA sản xuất** vì nhà cung cấp chưa được chốt. Đặt
`SIGNATURE_PROVIDER=<providerCode>` và cài bean adapter tương ứng trước khi
dùng. Nếu chưa cấu hình, yêu cầu ký trả **503** và hợp đồng giữ DRAFT; hệ
thống không tạo chữ ký giả hoặc báo đã ký. Test adapter giả chỉ để kiểm tra
state machine, không chứng minh giá trị pháp lý của chữ ký. Không gộp HMAC
signed URL của Storage với chữ ký số tài liệu: URL chỉ là quyền tải tạm thời.

| Method | Path | Quyền | Kết quả |
|---|---|---|---|
| POST | `/api/contracts/tenants/{tenantId}/documents/{id}/signature-requests` | `CONTRACT_WRITE` + `SIGNATURE_REQUEST` | Yêu cầu CA ký hợp đồng DRAFT. |
| GET | `/api/signatures/tenants/{tenantId}/requests/{id}` | `SIGNATURE_READ` + COMPANY | Metadata, không có bytes hay provider ref. |
| POST | `/api/signatures/tenants/{tenantId}/requests/{id}/poll` | `SIGNATURE_REQUEST` + COMPANY | Đồng bộ kết quả đã xác minh từ adapter; idempotent. |

`SignaturePermissions` cấp cho ADMIN/HR qua `./crew upgrade`. Không phát
event trước khi CA xác minh. Integration test dùng Testcontainers, JWT thật
và fake adapter; chạy `./mvnw clean verify` cho Modulith và event listener.
