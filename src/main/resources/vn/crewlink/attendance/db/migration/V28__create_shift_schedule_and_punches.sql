-- Migration: V28__create_shift_schedule_and_punches.sql
-- Module: attendance
-- Created: 2026-10-01 12:48:33

CREATE TABLE attendance_shift_patterns (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	code VARCHAR(80) NOT NULL,
	name VARCHAR(255) NOT NULL,
	mode VARCHAR(20) NOT NULL CHECK (mode IN ('FIXED', 'ROTATING')),
	shift_start TIME NOT NULL,
	shift_end TIME NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_shift UNIQUE (tenant_id, code)
);
CREATE TABLE attendance_schedules (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	work_site_id UUID REFERENCES work_sites(id),
	shift_pattern_id UUID NOT NULL REFERENCES attendance_shift_patterns(id),
	work_date DATE NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_schedule UNIQUE (employee_id, work_date)
);
CREATE INDEX ix_attendance_schedule_site_date ON attendance_schedules(tenant_id, work_site_id, work_date);
CREATE TABLE attendance_punches (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	work_site_id UUID REFERENCES work_sites(id),
	source VARCHAR(20) NOT NULL CHECK (source IN ('GPS', 'FACE', 'WIFI', 'QR', 'DEVICE')),
	direction VARCHAR(3) NOT NULL CHECK (direction IN ('IN', 'OUT')),
	external_event_id VARCHAR(150) NOT NULL,
	occurred_at TIMESTAMPTZ NOT NULL,
	latitude NUMERIC(10,7),
	longitude NUMERIC(10,7),
	actor_user_id UUID REFERENCES users(id),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_event UNIQUE (tenant_id, source, external_event_id),
	CONSTRAINT ck_attendance_coordinate_pair CHECK ((latitude IS NULL) = (longitude IS NULL)),
	CONSTRAINT ck_attendance_gps_coordinates CHECK (source <> 'GPS' OR latitude IS NOT NULL)
);
CREATE INDEX ix_attendance_employee_time ON attendance_punches(tenant_id, employee_id, occurred_at);
CREATE TABLE attendance_explanations (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	work_date DATE NOT NULL,
	reason TEXT NOT NULL,
	status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
	approval_request_id UUID,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_explanation UNIQUE (employee_id, work_date)
);
CREATE TABLE attendance_month_closures (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	year INTEGER NOT NULL,
	month INTEGER NOT NULL,
	closed_by UUID NOT NULL REFERENCES users(id),
	closed_at TIMESTAMPTZ NOT NULL,
	punch_count INTEGER NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_month UNIQUE (tenant_id, year, month),
	CONSTRAINT ck_attendance_month CHECK (year BETWEEN 2000 AND 2100 AND month BETWEEN 1 AND 12)
);
CREATE TABLE attendance_month_lines (
	id UUID PRIMARY KEY,
	closure_id UUID NOT NULL REFERENCES attendance_month_closures(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	worked_minutes INTEGER NOT NULL CHECK (worked_minutes >= 0),
	days_present INTEGER NOT NULL CHECK (days_present >= 0),
	explanation_days INTEGER NOT NULL CHECK (explanation_days >= 0),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_month_line UNIQUE (closure_id, employee_id)
);
