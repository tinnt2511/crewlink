-- Migration: V76__add_punch_device_and_fraud_suspects.sql
-- Module: attendance

-- Định danh thiết bị/Wifi/kiosk của lần chấm để đồ thị Neo4j phát hiện chấm hộ, dùng chung điện thoại.
-- device_id do ứng dụng khai báo (nên là mã cài đặt ứng dụng đã băm), nullable vì web/máy chấm công cũ không có.
ALTER TABLE attendance_punches ADD COLUMN device_id VARCHAR(100);
ALTER TABLE attendance_punches ADD COLUMN wifi_bssid VARCHAR(17);
ALTER TABLE attendance_punches ADD COLUMN kiosk_id UUID;

-- Kết quả job phân tích đồ thị (graph) đẩy về Postgres để HR xử lý; Postgres là nguồn gốc, đồ thị chỉ sinh ra tín hiệu.
CREATE TABLE attendance_fraud_suspects (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	kind VARCHAR(20) NOT NULL CHECK (kind IN ('SHARED_DEVICE', 'CO_PUNCH_PAIR', 'CO_PUNCH_CLUSTER')),
	-- Khóa ổn định của đối tượng nghi vấn (thiết bị, cặp, cụm) để job chạy lại mỗi đêm không sinh bản sao.
	subject_key VARCHAR(300) NOT NULL,
	employee_ids JSONB NOT NULL,
	risk_score DOUBLE PRECISION NOT NULL,
	window_from TIMESTAMPTZ NOT NULL,
	window_to TIMESTAMPTZ NOT NULL,
	-- Đường dẫn giải thích: thiết bị, thời điểm, số lần.
	evidence JSONB NOT NULL,
	status VARCHAR(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED', 'DISMISSED')),
	resolution_note VARCHAR(500),
	resolved_by UUID,
	resolved_at TIMESTAMPTZ,
	detected_at TIMESTAMPTZ NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_attendance_fraud_subject UNIQUE (tenant_id, kind, subject_key)
);
CREATE INDEX ix_attendance_fraud_tenant_status ON attendance_fraud_suspects(tenant_id, status, risk_score DESC);
