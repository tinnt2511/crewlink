-- Migration: V39__create_payroll.sql
-- Module: payroll

CREATE TABLE payroll_components (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	code VARCHAR(60) NOT NULL,
	name VARCHAR(255) NOT NULL,
	kind VARCHAR(10) NOT NULL CHECK (kind IN ('EARNING', 'DEDUCTION', 'INFO')),
	sort_order INTEGER NOT NULL DEFAULT 0,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_payroll_component UNIQUE (tenant_id, code),
	CONSTRAINT ck_payroll_component_code CHECK (code ~ '^[a-z][a-z0-9_]{1,59}$')
);
CREATE TABLE payroll_component_versions (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	component_id UUID NOT NULL REFERENCES payroll_components(id),
	version INTEGER NOT NULL,
	formula TEXT NOT NULL,
	effective_from DATE NOT NULL,
	effective_to DATE,
	created_by UUID,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_payroll_component_version UNIQUE (component_id, version),
	CONSTRAINT ck_payroll_component_range CHECK (effective_to IS NULL OR effective_to > effective_from),
	CONSTRAINT excl_payroll_component_period EXCLUDE USING gist (
		component_id WITH =, daterange(effective_from, effective_to, '[)') WITH &&)
);
CREATE TABLE payroll_runs (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	year INTEGER NOT NULL,
	month INTEGER NOT NULL,
	status VARCHAR(10) NOT NULL CHECK (status IN ('DRAFT', 'LOCKED')),
	standard_days NUMERIC(5,2) NOT NULL CHECK (standard_days > 0),
	variance_threshold NUMERIC(6,2) NOT NULL CHECK (variance_threshold >= 0),
	calculated_by UUID NOT NULL,
	calculated_at TIMESTAMPTZ NOT NULL,
	locked_by UUID,
	locked_at TIMESTAMPTZ,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_payroll_run_period UNIQUE (tenant_id, year, month),
	CONSTRAINT ck_payroll_run_month CHECK (year BETWEEN 2000 AND 2100 AND month BETWEEN 1 AND 12),
	CONSTRAINT ck_payroll_run_lock CHECK ((status = 'LOCKED') = (locked_at IS NOT NULL))
);
CREATE TABLE payroll_payslips (
	id UUID PRIMARY KEY,
	run_id UUID NOT NULL REFERENCES payroll_runs(id),
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	status VARCHAR(10) NOT NULL CHECK (status IN ('OK', 'ERROR')),
	error_message VARCHAR(1000),
	note VARCHAR(500),
	gross NUMERIC(19,2) NOT NULL DEFAULT 0,
	deductions NUMERIC(19,2) NOT NULL DEFAULT 0,
	net NUMERIC(19,2) NOT NULL DEFAULT 0,
	previous_net NUMERIC(19,2),
	variance_percent NUMERIC(10,2),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_payroll_payslip UNIQUE (run_id, employee_id)
);
CREATE INDEX ix_payroll_payslip_employee ON payroll_payslips(tenant_id, employee_id);
CREATE TABLE payroll_payslip_lines (
	id UUID PRIMARY KEY,
	payslip_id UUID NOT NULL REFERENCES payroll_payslips(id) ON DELETE CASCADE,
	component_code VARCHAR(60) NOT NULL,
	component_name VARCHAR(255) NOT NULL,
	kind VARCHAR(10) NOT NULL,
	value NUMERIC(19,2) NOT NULL,
	formula TEXT NOT NULL,
	formula_version INTEGER NOT NULL,
	inputs JSONB NOT NULL,
	sort_order INTEGER NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_payroll_payslip_line UNIQUE (payslip_id, component_code)
);
