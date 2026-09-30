# Platform — hạ tầng dùng chung

## I. Giới Thiệu & Bối Cảnh Nghiệp Vụ
Module **Platform** chứa các abstraction và cấu hình dùng chung cho toàn bộ hệ thống CrewLink:
- API công khai nằm ở `vn.crewlink.platform`; không import `platform.internal` từ module khác.
- **Base Entity**: Cung cấp định danh khóa chính UUIDv7 và metadata thời gian tạo/sửa tự động.
- **Global Error Handling**: Chuẩn hóa lỗi trả về theo chuẩn quốc tế RFC 7807 (`ProblemDetail`).

---

## II. Các Thành Phần Cốt Lõi

### 1. `BaseEntity.java`:
- Mọi aggregate root entity trong toàn bộ dự án **bắt buộc phải kế thừa** `BaseEntity`.
- Sử dụng UUIDv7 do Hibernate sinh tự động (sắp xếp theo thời gian, tối ưu chỉ mục B-tree trên PostgreSQL).
- Tự động quản lý `createdAt` và `updatedAt` thông qua Hibernate `@CreationTimestamp` và `@UpdateTimestamp`.

### 3. `DynamicFlywayMigrationConfig.java`:
- Tự động phát hiện và nạp toàn bộ thư mục Flyway migration từ tất cả module (`classpath*:vn/crewlink/**/db/migration/*.sql`).
- Không cần khai báo cứng danh sách `locations` trong `application.yml`.

### 4. `ModularDatabaseSeederRunner.java`:
- Tự động phát hiện và thực thi các script seeder mẫu (`classpath*:vn/crewlink/**/db/seeder/*.sql`) theo thứ tự tên file khi truyền cờ `--crewlink.seeder.enabled=true`.

### 5. `ModuleDependencyValidator.java` & `@RequiredModules`:
- Cơ chế xác thực phụ thuộc module khi ứng dụng khởi động.
- Nếu một module (vd: `employee`) yêu cầu module khác (vd: `organization`) mà module phụ thuộc vắng mặt hoặc bị tắt, hệ thống sẽ dừng khởi động ngay lập tức và ném `ModuleDependencyException` với thông báo lỗi chi tiết.
- Kiểm thử tự động tại `vn.crewlink.platform.ModuleDependencyValidatorTest`.

---

## III. Hướng Dẫn Sử Dụng & Quy Ước Kiến Trúc

1. **Domain Events & Transactional Outbox (ADR-006)**:
   - Xem chi tiết tại: [docs/domain-events-guide.md](file:///Users/trungtin/StudySpace/SDH/crewlink/docs/domain-events-guide.md)
   - Tất cả event liên module phải đặt tại **root package** của module phát sinh, sử dụng Java `record`.
   - Publisher: `@Transactional` + `ApplicationEventPublisher`.
   - Subscriber: `@ApplicationModuleListener` (chạy async sau commit).

2. Khi tạo Entity mới:
   ```java
   @Entity
   @Table(name = "ten_bang")
   public class TenEntity extends BaseEntity { ... }
   ```
3. Khi bắt lỗi trong Service: Ném các exception chuẩn (`NoSuchElementException`, `IllegalArgumentException`), không cần try/catch trong Controller vì `GlobalExceptionHandler` sẽ tự động xử lý.

