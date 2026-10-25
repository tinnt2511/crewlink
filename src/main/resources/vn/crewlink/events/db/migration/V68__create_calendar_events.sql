-- Module events: lịch họp / lịch hoạt động.
-- Buổi lặp không lưu riêng: tính từ start_at + recurrence_rule (ADR-004); ngoại lệ từng buổi ở event_overrides.

CREATE TABLE calendar_events (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    group_id UUID REFERENCES employee_groups(id),
    audience VARCHAR(16) NOT NULL CHECK (audience IN ('GROUP','INVITED','COMPANY')),
    title VARCHAR(255) NOT NULL,
    description VARCHAR(4000),
    type VARCHAR(16) NOT NULL CHECK (type IN ('MEETING','ACTIVITY','TRAINING')),
    start_at TIMESTAMPTZ NOT NULL,
    end_at TIMESTAMPTZ NOT NULL,
    location VARCHAR(255),
    online_link VARCHAR(500),
    recurrence_rule VARCHAR(255),
    max_attendees INTEGER,
    reminder_minutes INTEGER,
    status VARCHAR(16) NOT NULL CHECK (status IN ('SCHEDULED','CANCELLED')),
    created_by UUID NOT NULL REFERENCES employees(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (end_at > start_at),
    CHECK ((audience = 'COMPANY') = (group_id IS NULL)),
    CHECK (max_attendees IS NULL OR max_attendees > 0),
    CHECK (reminder_minutes IS NULL OR reminder_minutes BETWEEN 0 AND 10080)
);
CREATE INDEX idx_calendar_events_tenant_start ON calendar_events (tenant_id, start_at) WHERE status = 'SCHEDULED';
CREATE INDEX idx_calendar_events_group ON calendar_events (group_id) WHERE status = 'SCHEDULED';
CREATE INDEX idx_calendar_events_reminder ON calendar_events (start_at) WHERE status = 'SCHEDULED' AND reminder_minutes IS NOT NULL;

CREATE TABLE event_invitees (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    event_id UUID NOT NULL REFERENCES calendar_events(id),
    employee_id UUID NOT NULL REFERENCES employees(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_event_invitees UNIQUE (event_id, employee_id)
);

-- occurrence_key = giờ bắt đầu gốc của buổi, nên dời giờ một buổi không làm mất câu trả lời.
CREATE TABLE event_rsvps (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    event_id UUID NOT NULL REFERENCES calendar_events(id),
    occurrence_key TIMESTAMPTZ NOT NULL,
    employee_id UUID NOT NULL REFERENCES employees(id),
    status VARCHAR(16) NOT NULL CHECK (status IN ('GOING','MAYBE','DECLINED')),
    checked_in BOOLEAN NOT NULL DEFAULT FALSE,
    checked_in_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_event_rsvps UNIQUE (event_id, occurrence_key, employee_id)
);
CREATE INDEX idx_event_rsvps_employee ON event_rsvps (employee_id, occurrence_key);

CREATE TABLE event_overrides (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    event_id UUID NOT NULL REFERENCES calendar_events(id),
    original_start TIMESTAMPTZ NOT NULL,
    cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    new_start TIMESTAMPTZ,
    new_end TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_event_overrides UNIQUE (event_id, original_start),
    CHECK (cancelled OR (new_start IS NOT NULL AND new_end IS NOT NULL AND new_end > new_start))
);
