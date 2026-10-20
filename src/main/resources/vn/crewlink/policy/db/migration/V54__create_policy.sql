-- Migration: V54__create_policy.sql
-- Module: policy
-- Chính sách (lương, OT, phụ cấp, quỹ phép) gán ở công ty / đơn vị / vị trí / cá nhân theo ngày hiệu lực.
-- Postgres là nguồn gốc; Neo4j chỉ chiếu để tra chính sách cụ thể nhất và giải thích nguồn gốc.

CREATE TABLE policies (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	type VARCHAR(20) NOT NULL CHECK (type IN ('SALARY', 'OVERTIME', 'ALLOWANCE', 'LEAVE')),
	name VARCHAR(255) NOT NULL,
	value JSONB NOT NULL DEFAULT '{}'::jsonb,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_policy_name UNIQUE (tenant_id, type, name)
);
CREATE INDEX ix_policies_tenant_type ON policies(tenant_id, type);

-- Mỗi (loại chính sách, đối tượng) chỉ có một chính sách hiệu lực tại một ngày: exclusion constraint chặn chồng lấn,
-- nên không cần quy tắc ưu tiên giữa các gán cùng cấp. policy_type được lặp ở đây chỉ để constraint dùng được.
-- target_id của cấp công ty (TENANT) chính là tenant_id.
CREATE TABLE policy_assignments (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	policy_id UUID NOT NULL REFERENCES policies(id),
	policy_type VARCHAR(20) NOT NULL,
	target_type VARCHAR(10) NOT NULL CHECK (target_type IN ('TENANT', 'ORG_UNIT', 'POSITION', 'EMPLOYEE')),
	target_id UUID NOT NULL,
	effective_from DATE NOT NULL,
	effective_to DATE,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT ck_policy_assignment_range CHECK (effective_to IS NULL OR effective_to > effective_from),
	CONSTRAINT ck_policy_assignment_tenant_target CHECK (target_type <> 'TENANT' OR target_id = tenant_id),
	CONSTRAINT excl_policy_assignment_period EXCLUDE USING gist (
		tenant_id WITH =, policy_type WITH =, target_type WITH =, target_id WITH =,
		daterange(effective_from, effective_to, '[)') WITH &&)
);
CREATE INDEX ix_policy_assignments_policy ON policy_assignments(policy_id);
CREATE INDEX ix_policy_assignments_target ON policy_assignments(tenant_id, policy_type, target_type, target_id);
