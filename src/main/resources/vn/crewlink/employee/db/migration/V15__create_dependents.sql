-- Người phụ thuộc được lưu theo nhân viên; khoảng đăng ký dùng [từ, đến).
-- Lưu bản ghi đã hủy để giữ dấu vết thay vì xóa dữ liệu phục vụ đối soát.
CREATE TABLE employee_dependents (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL REFERENCES employees (id),
    full_name VARCHAR(255) NOT NULL,
    relationship VARCHAR(30) NOT NULL,
    birth_date DATE NOT NULL,
    identity_number_enc TEXT,
    tax_code_enc TEXT,
    deduction_from DATE NOT NULL,
    deduction_to DATE,
    archived_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_dependent_deduction_dates CHECK (deduction_to IS NULL OR deduction_to > deduction_from),
    CONSTRAINT chk_dependent_relationship CHECK (relationship IN ('CHILD', 'SPOUSE', 'PARENT', 'OTHER'))
);

CREATE INDEX idx_employee_dependents_employee ON employee_dependents (employee_id, deduction_from DESC)
    WHERE archived_at IS NULL;
