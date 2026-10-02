CREATE TABLE leave_requests (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    employee_id UUID NOT NULL REFERENCES employees(id),
    kind VARCHAR(32) NOT NULL CHECK (kind IN ('ANNUAL','UNPAID','STATUTORY','OVERTIME','BUSINESS_TRIP','LATE','EARLY')),
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    requested_minutes INTEGER,
    reason VARCHAR(2000) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    approval_request_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (start_date <= end_date),
    CHECK (requested_minutes IS NULL OR requested_minutes > 0),
    CHECK ((kind IN ('OVERTIME','LATE','EARLY') AND requested_minutes IS NOT NULL)
        OR (kind NOT IN ('OVERTIME','LATE','EARLY') AND requested_minutes IS NULL))
);
CREATE INDEX idx_leave_requests_employee_dates ON leave_requests (tenant_id, employee_id, start_date, end_date);
CREATE INDEX idx_leave_requests_approval ON leave_requests (approval_request_id);
