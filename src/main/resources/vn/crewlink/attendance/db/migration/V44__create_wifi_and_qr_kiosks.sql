-- Migration: V44__create_wifi_and_qr_kiosks.sql
-- Module: attendance

-- Wifi nội bộ của công trình: nhân viên chấm bằng BSSID của điểm truy cập đang kết nối.
CREATE TABLE attendance_site_wifi (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	work_site_id UUID NOT NULL REFERENCES work_sites(id),
	bssid VARCHAR(17) NOT NULL CHECK (bssid ~ '^([0-9a-f]{2}:){5}[0-9a-f]{2}$'),
	ssid VARCHAR(64),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	-- Một BSSID thuộc đúng một công trình trong tenant để suy ra công trình từ BSSID.
	CONSTRAINT uq_attendance_wifi UNIQUE (tenant_id, bssid)
);
-- Kiosk hiển thị QR động: key chỉ lưu dạng băm; khóa ký QR dẫn xuất từ khóa gốc + id + key_version nên không lưu bí mật ký.
CREATE TABLE attendance_kiosks (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	work_site_id UUID NOT NULL REFERENCES work_sites(id),
	name VARCHAR(255) NOT NULL,
	key_hash VARCHAR(64) NOT NULL,
	key_version INTEGER NOT NULL DEFAULT 1,
	enabled BOOLEAN NOT NULL DEFAULT true,
	last_seen_at TIMESTAMPTZ,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_kiosk_key UNIQUE (key_hash)
);
CREATE INDEX ix_attendance_kiosk_tenant ON attendance_kiosks(tenant_id);
