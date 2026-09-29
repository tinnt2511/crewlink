-- Đăng nhập bằng số điện thoại + mật khẩu (FR-IAM-03). Số điện thoại đăng
-- nhập là duy nhất trên `users`, tách khỏi employees.phone (thông tin liên
-- hệ) — công nhân công trình có thể dùng chung số liên hệ nhưng không thể
-- dùng chung tài khoản đăng nhập.
CREATE TABLE users (
    id UUID PRIMARY KEY,
    employee_id UUID REFERENCES employees (id),
    phone VARCHAR(20) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_users_phone UNIQUE (phone),
    CONSTRAINT uq_users_employee UNIQUE (employee_id)
);

-- Role + permission cấu hình được (FR-IAM-01).
CREATE TABLE roles (
    id UUID PRIMARY KEY,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_roles_code UNIQUE (code)
);

CREATE TABLE permissions (
    id UUID PRIMARY KEY,
    code VARCHAR(100) NOT NULL,
    name VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_permissions_code UNIQUE (code)
);

CREATE TABLE role_permissions (
    role_id UUID NOT NULL REFERENCES roles (id),
    permission_id UUID NOT NULL REFERENCES permissions (id),
    PRIMARY KEY (role_id, permission_id)
);

-- Gán role kèm phạm vi dữ liệu (FR-IAM-02). scope_type = self / org_unit /
-- work_site / company; scope_id rỗng khi scope là self hoặc company.
--
-- LƯU Ý: bảng này mới chỉ LƯU scope, chưa có service nào GIẢI scope thành
-- danh sách employee_id qua cây tổ chức (ADR-004) — đó là việc của module
-- iam cần đọc organization.internal.OrgUnitVersion và
-- employee.internal.EmployeeAssignment, hiện đang là internal của module
-- khác nên không thể truy cập trực tiếp mà không phá ranh giới module.
-- Việc giải scope sẽ cần organization/employee công bố một API/query type ở
-- package gốc, hoặc một read model riêng nạp qua OrgUnitChanged/
-- EmployeeAssignmentChanged — chưa làm ở Sprint 1.
CREATE TABLE role_assignments (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id),
    role_id UUID NOT NULL REFERENCES roles (id),
    scope_type VARCHAR(30) NOT NULL,
    scope_id UUID,
    valid_from DATE NOT NULL,
    valid_to DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_role_assignments_scope
        CHECK (scope_type IN ('SELF', 'ORG_UNIT', 'WORK_SITE', 'COMPANY'))
);

CREATE INDEX idx_role_assignments_user ON role_assignments (user_id);

-- JWT access token 15 phút + refresh token xoay vòng: lưu hash (không lưu
-- token thô) để refresh token bị lộ trong log/DB dump không dùng được ngay;
-- replaced_by_id truy vết chuỗi xoay vòng, revoked_at cho phép thu hồi sớm
-- (logout, phát hiện tái sử dụng token cũ).
CREATE TABLE refresh_tokens (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id),
    token_hash VARCHAR(255) NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    replaced_by_id UUID REFERENCES refresh_tokens (id),
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);
