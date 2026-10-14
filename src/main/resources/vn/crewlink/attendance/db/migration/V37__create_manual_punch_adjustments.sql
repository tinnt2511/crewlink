-- Migration: V37__create_manual_punch_adjustments.sql
-- Module: attendance

-- Log thô là bất biến: nhập tay là bản ghi MỚI (nguồn MANUAL) và "sửa/xóa" là bản ghi hủy riêng, không đụng vào log gốc.
ALTER TABLE attendance_punches DROP CONSTRAINT attendance_punches_source_check;
ALTER TABLE attendance_punches ADD CONSTRAINT attendance_punches_source_check
	CHECK (source IN ('GPS', 'FACE', 'WIFI', 'QR', 'DEVICE', 'MANUAL'));

CREATE TABLE attendance_manual_entries (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	punch_id UUID NOT NULL UNIQUE REFERENCES attendance_punches(id),
	replaces_punch_id UUID REFERENCES attendance_punches(id),
	reason VARCHAR(500) NOT NULL,
	created_by UUID NOT NULL REFERENCES users(id),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE attendance_punch_voids (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	punch_id UUID NOT NULL UNIQUE REFERENCES attendance_punches(id),
	reason VARCHAR(500) NOT NULL,
	voided_by UUID NOT NULL REFERENCES users(id),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_attendance_manual_tenant ON attendance_manual_entries(tenant_id, created_at DESC);
CREATE INDEX ix_attendance_void_tenant ON attendance_punch_voids(tenant_id, created_at DESC);
