-- Module groups: nhóm nhân sự, thành viên, lịch sử vai trò và yêu cầu tham gia.
-- Bảng tên employee_groups để tránh từ khoá GROUPS của PostgreSQL.

CREATE TABLE employee_groups (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    name VARCHAR(255) NOT NULL,
    description VARCHAR(2000),
    type VARCHAR(16) NOT NULL CHECK (type IN ('DEPARTMENT','PROJECT','INTEREST')),
    visibility VARCHAR(16) NOT NULL CHECK (visibility IN ('PUBLIC','PRIVATE')),
    parent_id UUID REFERENCES employee_groups(id),
    created_by UUID NOT NULL REFERENCES employees(id),
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (length(btrim(name)) > 0),
    CHECK (parent_id IS NULL OR parent_id <> id)
);
CREATE INDEX idx_employee_groups_tenant_name ON employee_groups (tenant_id, name) WHERE deleted_at IS NULL;

CREATE TABLE group_members (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    group_id UUID NOT NULL REFERENCES employee_groups(id),
    employee_id UUID NOT NULL REFERENCES employees(id),
    role VARCHAR(16) NOT NULL CHECK (role IN ('OWNER','ADMIN','MEMBER')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_group_members UNIQUE (group_id, employee_id)
);
CREATE INDEX idx_group_members_employee ON group_members (tenant_id, employee_id);

CREATE TABLE group_member_role_history (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    group_id UUID NOT NULL REFERENCES employee_groups(id),
    employee_id UUID NOT NULL REFERENCES employees(id),
    role VARCHAR(16) NOT NULL CHECK (role IN ('OWNER','ADMIN','MEMBER')),
    effective_from TIMESTAMPTZ NOT NULL,
    effective_to TIMESTAMPTZ,
    changed_by UUID NOT NULL REFERENCES employees(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (effective_to IS NULL OR effective_to > effective_from),
    -- Một nhân viên chỉ có một vai trò hiệu lực tại một thời điểm trong cùng nhóm.
    CONSTRAINT excl_group_member_role_overlap EXCLUDE USING gist (
        group_id WITH =, employee_id WITH =, tstzrange(effective_from, effective_to, '[)') WITH &&)
);

CREATE TABLE group_join_requests (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id),
    group_id UUID NOT NULL REFERENCES employee_groups(id),
    employee_id UUID NOT NULL REFERENCES employees(id),
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    reviewed_by UUID REFERENCES employees(id),
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_group_join_request_pending ON group_join_requests (group_id, employee_id) WHERE status = 'PENDING';
