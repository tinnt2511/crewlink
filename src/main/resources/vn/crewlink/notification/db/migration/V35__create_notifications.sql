-- Migration: V35__create_notifications.sql
-- Module: notification

-- Hộp thư trong ứng dụng: luôn được ghi, là nguồn sự thật; các kênh ngoài chỉ là bản chuyển tiếp.
CREATE TABLE notifications (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	user_id UUID NOT NULL REFERENCES users(id),
	type VARCHAR(40) NOT NULL,
	title VARCHAR(200) NOT NULL,
	body VARCHAR(1000) NOT NULL,
	link VARCHAR(300),
	dedupe_key VARCHAR(200) NOT NULL,
	read_at TIMESTAMPTZ,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	-- Sự kiện được giao lại không tạo thông báo trùng.
	CONSTRAINT uq_notification_dedupe UNIQUE (user_id, dedupe_key)
);
CREATE INDEX ix_notification_user ON notifications(user_id, created_at DESC);
CREATE TABLE notification_deliveries (
	id UUID PRIMARY KEY,
	notification_id UUID NOT NULL REFERENCES notifications(id),
	channel VARCHAR(10) NOT NULL CHECK (channel IN ('EMAIL', 'ZNS', 'PUSH')),
	status VARCHAR(10) NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
	attempts INTEGER NOT NULL DEFAULT 0,
	next_attempt_at TIMESTAMPTZ NOT NULL,
	last_error VARCHAR(500),
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_notification_delivery UNIQUE (notification_id, channel)
);
CREATE INDEX ix_notification_delivery_due ON notification_deliveries(next_attempt_at) WHERE status = 'PENDING';
CREATE TABLE notification_preferences (
	id UUID PRIMARY KEY,
	user_id UUID NOT NULL UNIQUE REFERENCES users(id),
	email_enabled BOOLEAN NOT NULL DEFAULT true,
	zns_enabled BOOLEAN NOT NULL DEFAULT true,
	push_enabled BOOLEAN NOT NULL DEFAULT true,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE notification_devices (
	id UUID PRIMARY KEY,
	user_id UUID NOT NULL REFERENCES users(id),
	platform VARCHAR(10) NOT NULL CHECK (platform IN ('ANDROID', 'IOS', 'WEB')),
	token VARCHAR(500) NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_notification_device_token UNIQUE (token)
);
CREATE INDEX ix_notification_device_user ON notification_devices(user_id);
