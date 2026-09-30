-- Module Settings: Quản lý cấu hình doanh nghiệp (Tenant) và tùy chọn người dùng (User)
CREATE TABLE tenant_settings (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    setting_key VARCHAR(100) NOT NULL,
    setting_value TEXT NOT NULL,
    value_type VARCHAR(30) NOT NULL DEFAULT 'STRING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_tenant_settings_key UNIQUE (tenant_id, setting_key),
    CONSTRAINT chk_tenant_settings_type CHECK (value_type IN ('STRING', 'INTEGER', 'BOOLEAN', 'DECIMAL', 'JSON'))
);

CREATE INDEX idx_tenant_settings_lookup ON tenant_settings (tenant_id, setting_key);

CREATE TABLE user_settings (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    setting_key VARCHAR(100) NOT NULL,
    setting_value TEXT NOT NULL,
    value_type VARCHAR(30) NOT NULL DEFAULT 'STRING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_user_settings_key UNIQUE (user_id, setting_key),
    CONSTRAINT chk_user_settings_type CHECK (value_type IN ('STRING', 'INTEGER', 'BOOLEAN', 'DECIMAL', 'JSON'))
);

CREATE INDEX idx_user_settings_lookup ON user_settings (user_id, setting_key);
