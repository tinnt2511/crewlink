CREATE TABLE notification_preference (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    subject_type VARCHAR(30) NOT NULL,
    subject_id UUID NOT NULL,
    in_app_enabled BOOLEAN NOT NULL,
    mail_enabled BOOLEAN NOT NULL,
    push_enabled BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_notification_preference_subject UNIQUE (tenant_id, subject_type, subject_id),
    CONSTRAINT chk_notification_preference_subject CHECK (subject_type IN ('USER'))
);

CREATE TABLE notification_template (
    id UUID PRIMARY KEY,
    tenant_id UUID REFERENCES tenants (id),
    code VARCHAR(100) NOT NULL,
    channel_default VARCHAR(100) NOT NULL,
    title_template VARCHAR(500) NOT NULL,
    body_template TEXT NOT NULL,
    data_schema JSONB NOT NULL DEFAULT '[]',
    locale VARCHAR(10) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- UNIQUE (tenant_id, code, locale) coi NULL tenant là khác nhau, nên tách system và tenant.
CREATE UNIQUE INDEX uq_notification_template_system
    ON notification_template (code, locale) WHERE tenant_id IS NULL;
CREATE UNIQUE INDEX uq_notification_template_tenant
    ON notification_template (tenant_id, code, locale) WHERE tenant_id IS NOT NULL;

CREATE TABLE notification_message (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    recipient_user_id UUID NOT NULL,
    template_id UUID NOT NULL REFERENCES notification_template (id),
    template_code VARCHAR(100) NOT NULL,
    title VARCHAR(500) NOT NULL,
    body TEXT NOT NULL,
    data JSONB,
    channels JSONB NOT NULL,
    status VARCHAR(30) NOT NULL,
    idempotency_key VARCHAR(255),
    channels_result JSONB,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    scheduled_at TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_notification_message_status CHECK (status IN ('PENDING', 'SENDING', 'FAILED', 'SKIPPED', 'DEAD')),
    CONSTRAINT chk_notification_message_attempts CHECK (attempt_count >= 0)
);

CREATE UNIQUE INDEX uq_notification_message_idempotency
    ON notification_message (tenant_id, idempotency_key) WHERE idempotency_key IS NOT NULL;
CREATE INDEX idx_notification_message_due
    ON notification_message (status, next_attempt_at) WHERE status IN ('PENDING', 'FAILED');

CREATE TABLE notification_history (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    message_id UUID NOT NULL,
    recipient_user_id UUID NOT NULL,
    template_code VARCHAR(100) NOT NULL,
    title VARCHAR(500) NOT NULL,
    body TEXT NOT NULL,
    data JSONB,
    channels_result JSONB NOT NULL,
    idempotency_key VARCHAR(255),
    status VARCHAR(30) NOT NULL DEFAULT 'SUCCESS',
    read_at TIMESTAMPTZ,
    processed_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_notification_history_status CHECK (status IN ('SUCCESS'))
);

CREATE UNIQUE INDEX uq_notification_history_idempotency
    ON notification_history (tenant_id, idempotency_key) WHERE idempotency_key IS NOT NULL;
CREATE INDEX idx_notification_history_inbox
    ON notification_history (recipient_user_id, processed_at DESC);

-- COPY_START
INSERT INTO notification_preference (
    id, tenant_id, subject_type, subject_id,
    in_app_enabled, mail_enabled, push_enabled, created_at, updated_at
)
SELECT
    gen_random_uuid(),
    e.tenant_id,
    'USER',
    u.id,
    true,
    CASE WHEN mail.setting_value IS NULL THEN true ELSE lower(mail.setting_value) = 'true' END,
    CASE WHEN push.setting_value IS NULL THEN true ELSE lower(push.setting_value) = 'true' END,
    now(),
    now()
FROM users u
JOIN employees e ON e.id = u.employee_id
LEFT JOIN user_settings mail
    ON mail.user_id = u.id AND mail.setting_key = 'notification.email.enabled'
LEFT JOIN user_settings push
    ON push.user_id = u.id AND push.setting_key = 'notification.push.enabled'
WHERE mail.user_id IS NOT NULL OR push.user_id IS NOT NULL;

DELETE FROM user_settings
WHERE setting_key IN ('notification.email.enabled', 'notification.push.enabled');

DELETE FROM setting_definitions
WHERE code IN ('notification.email.enabled', 'notification.push.enabled');
-- COPY_END
