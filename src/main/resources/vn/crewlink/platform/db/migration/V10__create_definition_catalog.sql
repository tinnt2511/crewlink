-- Giá trị override vẫn ở tenant_settings/user_settings; không nhân bản default cho từng owner.
CREATE TABLE setting_definitions (
    code VARCHAR(100) PRIMARY KEY,
    module_name VARCHAR(100) NOT NULL,
    value_type VARCHAR(30) NOT NULL CHECK (value_type IN ('STRING', 'INTEGER', 'BOOLEAN', 'DECIMAL')),
    scope VARCHAR(30) NOT NULL CHECK (scope IN ('TENANT', 'USER')),
    default_value TEXT NOT NULL,
    description TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
