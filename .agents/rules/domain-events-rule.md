# Quy Tắc Định Nghĩa & Sử Dụng Domain Events

Mọi Agent hoặc lập trình viên khi làm việc với giao tiếp liên module hoặc cơ chế Transactional Outbox trên dự án CrewLink **BẮT BUỘC** phải tuân thủ các quy định sau:

---

## 1. Vị Trí Lưu Trữ Event (Visibility)
* **Bắt buộc đặt tại Root Package của Module**: Event dùng để giao tiếp liên module phải nằm trực tiếp dưới package của module (ví dụ `vn.crewlink.organization.OrgUnitChanged`, `vn.crewlink.employee.EmployeeAssignmentChanged`).
* **Tuyệt đối không đặt trong `internal/`**: Thư mục `internal/` được Spring Modulith bảo vệ; nếu đặt event trong `internal`, các module khác sẽ không thể lắng nghe hoặc vi phạm Modularity Check (`ModularityTests`).

---

## 2. Cách Định Nghĩa Event
* Sử dụng Java **`record`** bất biến (immutable).
* Không mang JPA Entity bên trong event, chỉ truyền các ID nguyên thủy (`UUID`), String, LocalDate, Instant.
* Tự động khởi tạo `occurredAt = Instant.now()` nếu giá trị truyền vào là `null`.

---

## 3. Cách Phát Sinh Event (Publisher)
* Inject `ApplicationEventPublisher`.
* Method phát sinh event **phải được bọc trong `@Transactional`** để Spring Modulith ghi dữ liệu vào bảng Transactional Outbox (`event_publication`) trong cùng transaction PostgreSQL.

---

## 4. Cách Lắng Nghe Event (Subscriber / Projector)
* Sử dụng annotation **`@ApplicationModuleListener`** trên phương thức xử lý event.
* Xử lý idempotent (sử dụng MERGE / ON CONFLICT) khi ghi sang Neo4j hoặc downstream data store.

---

## 5. Viết Test
* Mọi event phát sinh và đồng bộ phải có Integration Test tương ứng sử dụng `Awaitility` để kiểm tra tính toàn vẹn dữ liệu.
