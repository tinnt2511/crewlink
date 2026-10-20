-- Migration: V53__create_roster.sql
-- Module: roster
-- Nguồn dữ liệu gốc cho đồ thị gợi ý thay ca (Neo4j chỉ là read model đồng bộ qua domain event).

CREATE TABLE roster_skills (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	code VARCHAR(80) NOT NULL,
	name VARCHAR(255) NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_roster_skill UNIQUE (tenant_id, code)
);

CREATE TABLE roster_lines (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	code VARCHAR(80) NOT NULL,
	name VARCHAR(255) NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_roster_line UNIQUE (tenant_id, code)
);

-- Kỹ năng bắt buộc của dây chuyền: (:Line)-[:REQUIRES {minLevel}]->(:Skill)
CREATE TABLE roster_line_requirements (
	line_id UUID NOT NULL REFERENCES roster_lines(id) ON DELETE CASCADE,
	skill_id UUID NOT NULL REFERENCES roster_skills(id),
	min_level INTEGER NOT NULL CHECK (min_level BETWEEN 1 AND 5),
	PRIMARY KEY (line_id, skill_id)
);

-- Hồ sơ kỹ năng của nhân viên: (:Employee)-[:HAS_SKILL {level}]->(:Skill)
CREATE TABLE roster_employee_skill_profiles (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_roster_skill_profile UNIQUE (employee_id)
);
CREATE TABLE roster_employee_skills (
	profile_id UUID NOT NULL REFERENCES roster_employee_skill_profiles(id) ON DELETE CASCADE,
	skill_id UUID NOT NULL REFERENCES roster_skills(id),
	level INTEGER NOT NULL CHECK (level BETWEEN 1 AND 5),
	PRIMARY KEY (profile_id, skill_id)
);

-- Ô ca trên dây chuyền: (:ShiftSlot)-[:ON]->(:Line), (:Employee)-[:ROSTERED {date}]->(:ShiftSlot)
CREATE TABLE roster_slots (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	line_id UUID NOT NULL REFERENCES roster_lines(id),
	work_date DATE NOT NULL,
	start_at TIMESTAMPTZ NOT NULL,
	end_at TIMESTAMPTZ NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT ck_roster_slot_time CHECK (end_at > start_at AND end_at - start_at <= interval '16 hours')
);
CREATE INDEX ix_roster_slots_tenant_date ON roster_slots(tenant_id, work_date);
CREATE TABLE roster_slot_members (
	slot_id UUID NOT NULL REFERENCES roster_slots(id) ON DELETE CASCADE,
	employee_id UUID NOT NULL REFERENCES employees(id),
	PRIMARY KEY (slot_id, employee_id)
);
CREATE INDEX ix_roster_slot_members_employee ON roster_slot_members(employee_id);

-- Nhân viên muốn nhận ô ca của người khác: (:Employee)-[:WANTS_SWAP {date}]->(:ShiftSlot)
CREATE TABLE roster_swap_wants (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	slot_id UUID NOT NULL REFERENCES roster_slots(id) ON DELETE CASCADE,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_roster_swap_want UNIQUE (employee_id, slot_id)
);
CREATE INDEX ix_roster_swap_wants_tenant ON roster_swap_wants(tenant_id);
