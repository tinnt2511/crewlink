# RULE: Bắt Buộc Viết Test Function & Kiểm Thử Tự Động (Mandatory Testing Rule)

## 1. Nguyên Tắc Bắt Buộc (Core Principle)

Mọi AI coding agent khi phát triển, thêm mới hoặc chỉnh sửa code trong dự án **BẮT BUỘC PHẢI VIẾT TEST FUNCTION**. 

> **Không có code nào được coi là hoàn thành nếu chưa có test đi kèm và test chưa chạy xanh (Pass 100%).**

---

## 2. Tiêu Chuẩn & Yêu Cầu Test Cho Từng Tầng

### I. Backend Testing (`crewlink`)

Mỗi service, controller, event listener hoặc utility function mới **bắt buộc** phải có test tương ứng:

1. **Integration Tests (Testcontainers - Postgres & Neo4j)**:
   - **Vị trí**: `src/test/java/vn/crewlink/{module}/`
   - **Phạm vi bắt buộc kiểm tra**:
     - Luồng gọi REST API thật qua `TestRestTemplate` (kèm JWT Token xác thực thật).
     - Kiểm tra tính đúng đắn của dữ liệu trong PostgreSQL (bao gồm *Effective Dating*, đóng bản ghi cũ, mở bản ghi mới, chống chồng lấn *exclusion constraint*).
     - Kiểm tra sự kiện Domain Event được phát và **Neo4j Projector** cập nhật chính xác nút/cạnh đồ thị (sử dụng `Awaitility.await()` để đợi async event).
     - Kiểm tra xử lý ngoại lệ: `401 Unauthorized` (thiếu/sai token), `403 Forbidden` (thiếu permission), `404 Not Found`, `400 Bad Request` trả về chuẩn `ProblemDetail` (RFC 7807).

2. **Unit Tests**:
   - Kiểm tra các hàm logic phức tạp, validation, thuật toán tính toán hoặc mapping dữ liệu.
   - Kiểm thử đầy đủ cả **Happy Path** (thành công) và **Sad Path** (lỗi, dữ liệu biên, dữ liệu trùng lặp).

3. **Kiểm Tra Ranh Giới Module (Spring Modulith Gate)**:
   - File `vn.crewlink.ModularityTests` (`ApplicationModules.of(CrewlinkApplication.class).verify()`) là gate bắt buộc.
   - Tuyệt đối không để xảy ra vi phạm import vòng hoặc truy cập trái phép vào `*.internal` của module khác.

---

### II. Frontend Testing (`crewlink-web`)

- Khi tạo component hoặc form nghiệp vụ:
  - Đảm bảo TypeScript compile không có lỗi (`tsc -b`).
  - Kiểm tra các trạng thái giao diện: Loading, Error, Empty, Success.
  - Kiểm tra form validation trước khi gửi request.

---

## 3. Quy Trình Kiểm Thử Bắt Buộc Trước Khi Hoàn Thành (Definition of Done)

Trước khi thông báo hoàn thành nhiệm vụ cho User, AI agent **bắt buộc phải thực thi lệnh kiểm tra**:

1. **Backend**:
   ```bash
   export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
   ./mvnw clean verify
   ```
   *(Toàn bộ các test suite, bao gồm ModularityTests và IntegrationTests trên Testcontainers, phải Pass 100%)*

2. **Frontend**:
   ```bash
   npm run build
   ```
   *(TypeScript và Vite build phải hoàn thành với mã thoát 0, không có lỗi unused/type)*

3. **Cập nhật tài liệu**:
   - Ghi chú các test case mới vào mục `VI. Hướng Dẫn Kiểm Thử` trong file `README.md` của module tương ứng.
