-- Bảng do Spring Modulith (spring-modulith-starter-jpa) quản lý qua entity
-- DefaultJpaEventPublication — đây là "outbox" theo ADR-006: mỗi event publish
-- trong transaction nghiệp vụ được ghi vào bảng này, worker đánh dấu completed
-- sau khi mọi @ApplicationModuleListener xử lý xong; consumer phải idempotent.
--
-- DDL lấy trực tiếp từ Hibernate (ddl-auto=create trên entity thật, Spring
-- Modulith 2.1.1) để đảm bảo khớp 100% với những gì Hibernate sẽ validate.
CREATE TABLE event_publication (
    id UUID PRIMARY KEY,
    listener_id VARCHAR(255) NOT NULL,
    event_type VARCHAR(255) NOT NULL,
    -- JSON serialize của event thật (nhiều UUID) vượt quá 255 ký tự dễ dàng;
    -- Hibernate mapping String không khai length nên TEXT vẫn qua được
    -- ddl-auto=validate.
    serialized_event TEXT NOT NULL,
    publication_date TIMESTAMPTZ(6) NOT NULL,
    completion_date TIMESTAMPTZ(6),
    completion_attempts INTEGER NOT NULL,
    last_resubmission_date TIMESTAMPTZ(6),
    status VARCHAR(255),
    CONSTRAINT event_publication_status_check
        CHECK (status IN ('PUBLISHED', 'PROCESSING', 'COMPLETED', 'FAILED', 'RESUBMITTED'))
);
