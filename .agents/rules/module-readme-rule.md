# RULE: Bắt Buộc Tạo và Duy Trì README.md Chi Tiết Cho Từng Module

## 1. Nguyên Tắc Bắt Buộc (Mandatory Rule)

Mọi AI coding agent (Antigravity, Claude, Cursor, Copilot...) khi thao tác trong dự án **BẮT BUỘC** phải tuân thủ:

1. **Mỗi module phải có file `README.md` riêng**:
   - Trong Backend (`crewlink/src/main/java/vn/crewlink/{module_name}/README.md`): áp dụng cho tất cả các module (`shared`, `organization`, `employee`, `iam`, `graph` và bất kỳ module mới nào).
   - Trong Frontend (`crewlink-web/src/...` hoặc từng cụm feature): có tài liệu hướng dẫn giao diện, state và luồng API.
2. **README phải được ghi CÀNG CHI TIẾT CÀNG TỐT** — không viết qua loa hay chung chung.
3. **Luôn cập nhật README khi thay đổi code**: Khi thêm mới/chỉnh sửa Entity, API endpoint, Domain Event, Migration DB, Logic nghiệp vụ hay Permissions, agent **bắt buộc phải cập nhật `README.md` của module tương ứng** trước khi hoàn thành nhiệm vụ.

---

## 2. Cấu Trúc Chuẩn Cho File `README.md` Của Mỗi Module

Mỗi file `README.md` của module cần có đầy đủ các mục sau:

### I. Giới Thiệu & Bối Cảnh Nghiệp Vụ (Overview & Business Context)
- Mục đích và phạm vi trách nhiệm của module.
- Các quy tắc nghiệp vụ cốt lõi (Business Rules, Effective Dating, Invariants).

### II. Public API & Domain Events (Giao Tiếp Chéo Module)
- Danh sách các Public Class / Record / Event ở package gốc của module (những thứ module khác được phép import).
- Chi tiết Payload và ý nghĩa của từng **Domain Event** được phát ra (`ApplicationEventPublisher`).

### III. Chi Tiết Triển Khai Nội Bộ (Internal Implementation - `*.internal`)
- **Mô hình Dữ liệu & Database Schema**: Bảng DB liên quan, khóa chính, ràng buộc (`EXCLUDE USING gist`, `UNIQUE`, `CHECK`), Flyway migrations.
- **Entities & Aggregate Roots**: Danh sách entity, mối quan hệ, các trường quan trọng.
- **Services & Use Cases**: Các hàm xử lý nghiệp vụ chính, transaction boundary (`@Transactional`).
- **REST API Endpoints**: Bảng chi tiết Method, Path, Request Body, Response, Status Code.

### IV. Bảo Mật & Phân Quyền (Security & Permissions)
- Danh sách Permission codes yêu cầu (`@PreAuthorize("hasAuthority('...')")`).
- Quyền của từng Role tương ứng (`ADMIN`, `HR`, `MANAGER`, `EMPLOYEE`).

### V. Đồ Thị & Sự Kiện (Graph / Event Integration - nếu có)
- Cách thức module tương tác với Neo4j hoặc các module khác qua Spring Modulith listener.
- Câu lệnh Cypher và cơ chế Idempotent xử lý event.

### VI. Hướng Dẫn Kiểm Thử (Testing Guide)
- Vị trí các test files (Unit Test, Integration Test với Testcontainers).
- Lệnh chạy test cụ thể cho module.

---

## 3. Danh Sách Kiểm Tra Khi Hoàn Thành Task (Definition of Done)

Trước khi báo cáo hoàn thành cho User:
- [ ] Code compile và test xanh (`./mvnw clean verify` hoặc `npm run build`).
- [ ] File `README.md` của module đã được tạo mới hoặc cập nhật đầy đủ các thay đổi.
- [ ] Không có thông tin sai lệch giữa code thực tế và nội dung tài liệu trong `README.md`.
