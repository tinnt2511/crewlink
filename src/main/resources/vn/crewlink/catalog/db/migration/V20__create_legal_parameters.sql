-- Migration: V20__create_legal_parameters.sql
-- Module: catalog
-- Created: 2026-10-01 12:03:59

CREATE TABLE legal_parameter_versions (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    code VARCHAR(80) NOT NULL,
    region_code VARCHAR(30) NOT NULL DEFAULT '',
    bracket_from NUMERIC(18, 2) NOT NULL DEFAULT -1,
    bracket_to NUMERIC(18, 2),
    value NUMERIC(18, 4) NOT NULL,
    unit VARCHAR(10) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    legal_reference VARCHAR(255) NOT NULL,
    source_url VARCHAR(1000) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_legal_parameter_code CHECK (code IN ('SOCIAL_INSURANCE_EMPLOYEE_RATE', 'SOCIAL_INSURANCE_EMPLOYER_RATE', 'REGIONAL_MINIMUM_WAGE', 'PERSONAL_INCOME_TAX_BRACKET')),
    CONSTRAINT chk_legal_parameter_unit CHECK (unit IN ('PERCENT', 'VND')),
    CONSTRAINT chk_legal_parameter_value CHECK (value >= 0),
    CONSTRAINT chk_legal_parameter_dates CHECK (effective_to IS NULL OR effective_to > effective_from),
    CONSTRAINT chk_legal_parameter_bracket CHECK (bracket_from = -1 OR (bracket_from >= 0 AND (bracket_to IS NULL OR bracket_to > bracket_from))),
    CONSTRAINT chk_legal_parameter_shape CHECK (
        (code IN ('SOCIAL_INSURANCE_EMPLOYEE_RATE', 'SOCIAL_INSURANCE_EMPLOYER_RATE') AND region_code = '' AND bracket_from = -1 AND bracket_to IS NULL AND unit = 'PERCENT' AND value <= 100)
        OR (code = 'REGIONAL_MINIMUM_WAGE' AND region_code <> '' AND bracket_from = -1 AND bracket_to IS NULL AND unit = 'VND')
        OR (code = 'PERSONAL_INCOME_TAX_BRACKET' AND region_code = '' AND bracket_from >= 0 AND unit = 'PERCENT' AND value <= 100)
    ),
    CONSTRAINT excl_legal_parameter_period EXCLUDE USING gist (
        tenant_id WITH =, code WITH =, region_code WITH =, bracket_from WITH =,
        daterange(effective_from, effective_to, '[)') WITH &&
    ),
    CONSTRAINT excl_tax_bracket_overlap EXCLUDE USING gist (
        tenant_id WITH =, code WITH =,
        numrange(bracket_from, bracket_to, '[)') WITH &&,
        daterange(effective_from, effective_to, '[)') WITH &&
    ) WHERE (code = 'PERSONAL_INCOME_TAX_BRACKET')
);
CREATE INDEX idx_legal_parameter_lookup ON legal_parameter_versions (tenant_id, code, effective_from DESC);
