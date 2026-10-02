-- Mỗi nhân viên có tối đa một tài khoản nhận lương chính chưa hủy.
-- Số tài khoản mã hóa tại tầng ứng dụng; bốn ký tự cuối dùng cho danh sách.
CREATE TABLE employee_bank_accounts (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL REFERENCES employees (id),
    encryption_id UUID NOT NULL,
    bank_name VARCHAR(255) NOT NULL,
    bank_code VARCHAR(20),
    branch_name VARCHAR(255),
    account_holder_name VARCHAR(255) NOT NULL,
    account_number_enc TEXT NOT NULL,
    account_number_last4 VARCHAR(4) NOT NULL,
    is_primary BOOLEAN NOT NULL DEFAULT FALSE,
    archived_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_employee_bank_accounts_active_primary
    ON employee_bank_accounts (employee_id) WHERE is_primary AND archived_at IS NULL;
CREATE INDEX idx_employee_bank_accounts_active_employee
    ON employee_bank_accounts (employee_id, created_at) WHERE archived_at IS NULL;
