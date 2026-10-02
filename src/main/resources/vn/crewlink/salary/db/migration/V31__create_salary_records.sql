CREATE TABLE salary_records (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	base_salary NUMERIC(19,2) NOT NULL CHECK (base_salary >= 0),
	allowance NUMERIC(19,2) NOT NULL CHECK (allowance >= 0),
	currency VARCHAR(3) NOT NULL,
	effective_from DATE NOT NULL,
	effective_to DATE,
	reason VARCHAR(500),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT salary_records_range CHECK (effective_to IS NULL OR effective_to > effective_from),
	CONSTRAINT salary_records_no_overlap EXCLUDE USING gist (employee_id WITH =, daterange(effective_from, effective_to, '[)') WITH &&)
);
CREATE INDEX ix_salary_records_employee ON salary_records(tenant_id, employee_id, effective_from DESC);
