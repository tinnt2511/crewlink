-- Migration: V42__create_zkteco_devices.sql
-- Module: integration

CREATE TABLE integration_zk_devices (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	serial_number VARCHAR(60) NOT NULL,
	name VARCHAR(255) NOT NULL,
	work_site_id UUID NOT NULL REFERENCES work_sites(id),
	direction_mode VARCHAR(12) NOT NULL CHECK (direction_mode IN ('STATUS', 'AUTO_TOGGLE')),
	timezone VARCHAR(60),
	allowed_ips VARCHAR(500),
	enabled BOOLEAN NOT NULL DEFAULT true,
	last_seen_at TIMESTAMPTZ,
	last_attlog_at TIMESTAMPTZ,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	-- Số serial là định danh duy nhất toàn hệ thống vì máy chỉ gửi SN, không gửi tenant.
	CONSTRAINT uq_zk_device_serial UNIQUE (serial_number)
);
CREATE INDEX ix_zk_device_tenant ON integration_zk_devices(tenant_id);
-- PIN trên máy -> nhân viên; không có dòng thì thử khớp PIN với mã nhân viên.
CREATE TABLE integration_zk_pins (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	pin VARCHAR(40) NOT NULL,
	employee_id UUID NOT NULL REFERENCES employees(id),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_zk_pin UNIQUE (tenant_id, pin)
);
-- Log thô nhận từ máy: bất biến, mỗi (máy, PIN, thời điểm) một dòng nên máy gửi lại không tạo trùng.
CREATE TABLE integration_zk_events (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	device_id UUID NOT NULL REFERENCES integration_zk_devices(id),
	pin VARCHAR(40) NOT NULL,
	occurred_at TIMESTAMPTZ NOT NULL,
	status_code INTEGER NOT NULL,
	verify_mode INTEGER NOT NULL,
	raw VARCHAR(500) NOT NULL,
	employee_id UUID REFERENCES employees(id),
	punch_id UUID,
	result VARCHAR(10) NOT NULL CHECK (result IN ('ACCEPTED', 'UNMATCHED', 'REJECTED')),
	detail VARCHAR(300),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_zk_event UNIQUE (device_id, pin, occurred_at)
);
CREATE INDEX ix_zk_event_tenant ON integration_zk_events(tenant_id, result, occurred_at DESC);
