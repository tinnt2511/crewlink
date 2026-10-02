-- Migration: V25__create_contracts_and_templates.sql
-- Module: contract
-- Created: 2026-10-01 12:40:43

CREATE TABLE contract_templates (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	code VARCHAR(80) NOT NULL,
	version INTEGER NOT NULL,
	name VARCHAR(255) NOT NULL,
	body TEXT NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_contract_template_version UNIQUE (tenant_id, code, version),
	CONSTRAINT ck_contract_template_version CHECK (version > 0)
);
CREATE TABLE contract_documents (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	template_id UUID NOT NULL REFERENCES contract_templates(id),
	parent_contract_id UUID REFERENCES contract_documents(id),
	kind VARCHAR(20) NOT NULL CHECK (kind IN ('CONTRACT', 'ADDENDUM')),
	effective_from DATE NOT NULL,
	effective_to DATE,
	status VARCHAR(30) NOT NULL CHECK (status IN ('DRAFT', 'PENDING_SIGNATURE', 'SIGNED', 'CANCELLED')),
	generated_file_id UUID NOT NULL REFERENCES stored_files(id),
	signature_request_id UUID,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT ck_contract_dates CHECK (effective_to IS NULL OR effective_to >= effective_from),
	CONSTRAINT ck_contract_parent CHECK ((kind = 'CONTRACT' AND parent_contract_id IS NULL)
		OR (kind = 'ADDENDUM' AND parent_contract_id IS NOT NULL))
);
CREATE INDEX ix_contract_employee ON contract_documents(tenant_id, employee_id, effective_to);
CREATE TABLE contract_expiry_alerts (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	contract_id UUID NOT NULL REFERENCES contract_documents(id),
	due_on DATE NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_contract_alert UNIQUE (contract_id, due_on)
);
