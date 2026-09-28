CREATE TABLE job_levels (
    id UUID PRIMARY KEY,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(255) NOT NULL,
    rank INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_job_levels_code UNIQUE (code)
);

CREATE TABLE positions (
    id UUID PRIMARY KEY,
    org_unit_id UUID NOT NULL REFERENCES org_units (id),
    job_level_id UUID NOT NULL REFERENCES job_levels (id),
    title VARCHAR(255) NOT NULL,
    headcount INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_positions_headcount CHECK (headcount > 0)
);

CREATE TABLE employees (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    code VARCHAR(50) NOT NULL,
    full_name VARCHAR(255) NOT NULL,
    birth_date DATE,
    national_id_enc TEXT,
    phone VARCHAR(30),
    email VARCHAR(255),
    avatar_url VARCHAR(500),
    hired_at DATE,
    terminated_at DATE,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_employees_tenant_code UNIQUE (tenant_id, code)
);

-- Phòng ban, vị trí, công trình, quản lý trực tiếp theo thời gian.
-- assignment_type: PRIMARY (chính thức) | TEMPORARY_TRANSFER (điều động).
-- Mỗi nhân viên chỉ có 1 assignment hiệu lực tại một ngày — không kiêm nhiệm
-- nhiều công trình cùng lúc.
CREATE TABLE employee_assignments (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL REFERENCES employees (id),
    org_unit_id UUID NOT NULL REFERENCES org_units (id),
    position_id UUID NOT NULL REFERENCES positions (id),
    work_site_id UUID REFERENCES work_sites (id),
    manager_id UUID REFERENCES employees (id),
    assignment_type VARCHAR(30) NOT NULL,
    is_primary BOOLEAN NOT NULL DEFAULT true,
    effective_from DATE NOT NULL,
    effective_to DATE,
    reason VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_employee_assignments_range CHECK (effective_to IS NULL OR effective_to > effective_from),
    CONSTRAINT excl_employee_assignments_no_overlap EXCLUDE USING gist (
        employee_id WITH =,
        daterange(effective_from, effective_to, '[)') WITH &&
    )
);

CREATE INDEX idx_employee_assignments_employee ON employee_assignments (employee_id);
CREATE INDEX idx_employee_assignments_org_unit ON employee_assignments (org_unit_id);
CREATE INDEX idx_employee_assignments_work_site ON employee_assignments (work_site_id);
