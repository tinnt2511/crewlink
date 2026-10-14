-- Migration: V34__create_timesheet_reviews.sql
-- Module: attendance

-- Xác nhận bảng công theo đơn vị và tháng: tổ trưởng -> quản lý -> (HR chốt tháng).
CREATE TABLE attendance_timesheet_reviews (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	org_unit_id UUID NOT NULL REFERENCES org_units(id),
	year INTEGER NOT NULL,
	month INTEGER NOT NULL,
	status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING_TEAM', 'TEAM_CONFIRMED', 'MANAGER_CONFIRMED')),
	team_confirmed_by UUID REFERENCES users(id),
	team_confirmed_at TIMESTAMPTZ,
	team_on_behalf_reason VARCHAR(500),
	manager_confirmed_by UUID REFERENCES users(id),
	manager_confirmed_at TIMESTAMPTZ,
	manager_on_behalf_reason VARCHAR(500),
	data_hash VARCHAR(64),
	dispute_until TIMESTAMPTZ,
	returned_by UUID REFERENCES users(id),
	return_reason VARCHAR(500),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_review UNIQUE (tenant_id, org_unit_id, year, month),
	CONSTRAINT ck_attendance_review_month CHECK (year BETWEEN 2000 AND 2100 AND month BETWEEN 1 AND 12)
);
CREATE TABLE attendance_disputes (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	org_unit_id UUID NOT NULL REFERENCES org_units(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	work_date DATE NOT NULL,
	reason VARCHAR(2000) NOT NULL,
	status VARCHAR(10) NOT NULL CHECK (status IN ('OPEN', 'ACCEPTED', 'REJECTED')),
	resolution_note VARCHAR(1000),
	resolved_by UUID REFERENCES users(id),
	resolved_at TIMESTAMPTZ,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL
);
-- Một khiếu nại đang mở cho mỗi nhân viên/ngày để tránh gửi trùng.
CREATE UNIQUE INDEX uq_attendance_dispute_open ON attendance_disputes(employee_id, work_date) WHERE status = 'OPEN';
CREATE INDEX ix_attendance_dispute_unit ON attendance_disputes(tenant_id, org_unit_id, work_date);
