-- Migration: V33__create_attendance_daily.sql
-- Module: attendance

ALTER TABLE attendance_shift_patterns
	ADD COLUMN break_minutes INTEGER NOT NULL DEFAULT 0 CHECK (break_minutes BETWEEN 0 AND 240),
	ADD COLUMN tolerance_minutes INTEGER NOT NULL DEFAULT 0 CHECK (tolerance_minutes BETWEEN 0 AND 120);

-- Công ngày là dữ liệu dẫn xuất: luôn tính lại được từ log + ca + đơn, không ai sửa trực tiếp.
CREATE TABLE attendance_daily (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	employee_id UUID NOT NULL REFERENCES employees(id),
	work_date DATE NOT NULL,
	shift_pattern_id UUID REFERENCES attendance_shift_patterns(id),
	day_type VARCHAR(10) NOT NULL CHECK (day_type IN ('WORKDAY', 'REST', 'HOLIDAY')),
	status VARCHAR(12) NOT NULL CHECK (status IN ('PENDING', 'PRESENT', 'ABSENT', 'INCOMPLETE', 'LEAVE', 'REST', 'HOLIDAY')),
	work_code VARCHAR(10) NOT NULL,
	first_in TIMESTAMPTZ,
	last_out TIMESTAMPTZ,
	worked_minutes INTEGER NOT NULL DEFAULT 0,
	late_minutes INTEGER NOT NULL DEFAULT 0,
	early_minutes INTEGER NOT NULL DEFAULT 0,
	night_minutes INTEGER NOT NULL DEFAULT 0,
	ot_weekday_minutes INTEGER NOT NULL DEFAULT 0,
	ot_rest_minutes INTEGER NOT NULL DEFAULT 0,
	ot_holiday_minutes INTEGER NOT NULL DEFAULT 0,
	paid_units NUMERIC(3,2) NOT NULL DEFAULT 0,
	anomalies JSONB NOT NULL DEFAULT '[]'::jsonb,
	calc_version INTEGER NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_daily UNIQUE (employee_id, work_date)
);
CREATE INDEX ix_attendance_daily_tenant_date ON attendance_daily(tenant_id, work_date);

ALTER TABLE attendance_month_lines
	ADD COLUMN late_minutes INTEGER NOT NULL DEFAULT 0,
	ADD COLUMN early_minutes INTEGER NOT NULL DEFAULT 0,
	ADD COLUMN night_minutes INTEGER NOT NULL DEFAULT 0,
	ADD COLUMN ot_weekday_minutes INTEGER NOT NULL DEFAULT 0,
	ADD COLUMN ot_rest_minutes INTEGER NOT NULL DEFAULT 0,
	ADD COLUMN ot_holiday_minutes INTEGER NOT NULL DEFAULT 0,
	ADD COLUMN paid_leave_days NUMERIC(5,2) NOT NULL DEFAULT 0,
	ADD COLUMN absent_days INTEGER NOT NULL DEFAULT 0;
