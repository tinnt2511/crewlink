-- Migration: V19__create_common_catalog.sql
-- Module: catalog
-- Created: 2026-10-01 12:03:54

CREATE TABLE catalog_items (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    kind VARCHAR(30) NOT NULL,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(255) NOT NULL,
    holiday_date DATE,
    shift_start TIME,
    shift_end TIME,
    active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_catalog_kind CHECK (kind IN ('CONTRACT_TYPE', 'LEAVE_TYPE', 'WORK_SHIFT', 'HOLIDAY')),
    CONSTRAINT chk_catalog_shape CHECK (
        (kind = 'HOLIDAY' AND holiday_date IS NOT NULL AND shift_start IS NULL AND shift_end IS NULL)
        OR (kind = 'WORK_SHIFT' AND holiday_date IS NULL AND shift_start IS NOT NULL AND shift_end IS NOT NULL)
        OR (kind IN ('CONTRACT_TYPE', 'LEAVE_TYPE') AND holiday_date IS NULL AND shift_start IS NULL AND shift_end IS NULL)
    ),
    CONSTRAINT uq_catalog_item_code UNIQUE (tenant_id, kind, code)
);
CREATE INDEX idx_catalog_items_kind ON catalog_items (tenant_id, kind, active);
