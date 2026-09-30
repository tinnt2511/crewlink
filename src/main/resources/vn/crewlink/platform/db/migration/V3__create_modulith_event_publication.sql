-- Bảng lưu trữ event outbox của Spring Modulith (ADR-006: Transactional Outbox)
CREATE TABLE event_publication (
    id UUID PRIMARY KEY,
    listener_id VARCHAR(500) NOT NULL,
    event_type VARCHAR(255) NOT NULL,
    serialized_event TEXT NOT NULL,
    publication_date TIMESTAMPTZ NOT NULL,
    completion_date TIMESTAMPTZ,
    completion_attempts INT NOT NULL DEFAULT 0,
    last_resubmission_date TIMESTAMPTZ,
    status VARCHAR(50)
);

CREATE INDEX idx_event_publication_status_pub_date
    ON event_publication (status, publication_date);

CREATE INDEX idx_event_publication_completion_date
    ON event_publication (completion_date);
