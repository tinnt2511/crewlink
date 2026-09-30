-- Cần cho exclusion constraint dùng toán tử bằng (=) kết hợp với daterange (&&) bên dưới.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE tenants (
    id UUID PRIMARY KEY,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_tenants_code UNIQUE (code)
);

CREATE TABLE org_units (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    code VARCHAR(50) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_org_units_tenant_code UNIQUE (tenant_id, code)
);

-- Phiên bản có hiệu lực của org_unit: tên, cha, trưởng đơn vị theo thời gian.
-- Không chồng lấn khoảng hiệu lực trên cùng org_unit_id.
CREATE TABLE org_unit_versions (
    id UUID PRIMARY KEY,
    org_unit_id UUID NOT NULL REFERENCES org_units (id),
    parent_id UUID REFERENCES org_units (id),
    name VARCHAR(255) NOT NULL,
    head_employee_id UUID,
    effective_from DATE NOT NULL,
    effective_to DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_org_unit_versions_range CHECK (effective_to IS NULL OR effective_to > effective_from),
    CONSTRAINT excl_org_unit_versions_no_overlap EXCLUDE USING gist (
        org_unit_id WITH =,
        daterange(effective_from, effective_to, '[)') WITH &&
    )
);

CREATE INDEX idx_org_unit_versions_org_unit ON org_unit_versions (org_unit_id);

CREATE TABLE work_sites (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    name VARCHAR(255) NOT NULL,
    address VARCHAR(500),
    lat DECIMAL(9, 6),
    lng DECIMAL(9, 6),
    radius_m INTEGER,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_work_sites_radius CHECK (radius_m IS NULL OR radius_m > 0)
);
