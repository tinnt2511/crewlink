-- Dữ liệu tham chiếu (roles/permissions) — an toàn để đóng gói trong
-- migration vì không chứa thông tin đăng nhập của ai cả, khác với dữ liệu
-- người dùng thật (không được seed ở đây, xem README).
INSERT INTO roles (id, code, name) VALUES
    ('00000000-0000-0000-0001-000000000001', 'ADMIN', 'Quản trị hệ thống'),
    ('00000000-0000-0000-0001-000000000002', 'HR', 'Chuyên viên / trưởng phòng HR'),
    ('00000000-0000-0000-0001-000000000003', 'MANAGER', 'Quản lý trực tiếp / chỉ huy công trình'),
    ('00000000-0000-0000-0001-000000000004', 'EMPLOYEE', 'Nhân viên');

INSERT INTO permissions (id, code, name) VALUES
    ('00000000-0000-0000-0002-000000000001', 'EMPLOYEE_ASSIGNMENT_WRITE', 'Điều động nhân viên'),
    ('00000000-0000-0000-0002-000000000002', 'EMPLOYEE_ASSIGNMENT_READ', 'Xem quá trình công tác nhân viên');

-- ADMIN/HR/MANAGER điều động được (PRD: HR điều động, quản lý cũng "điều
-- động" đội nhóm mình phụ trách); EMPLOYEE chỉ xem.
INSERT INTO role_permissions (role_id, permission_id) VALUES
    ('00000000-0000-0000-0001-000000000001', '00000000-0000-0000-0002-000000000001'),
    ('00000000-0000-0000-0001-000000000001', '00000000-0000-0000-0002-000000000002'),
    ('00000000-0000-0000-0001-000000000002', '00000000-0000-0000-0002-000000000001'),
    ('00000000-0000-0000-0001-000000000002', '00000000-0000-0000-0002-000000000002'),
    ('00000000-0000-0000-0001-000000000003', '00000000-0000-0000-0002-000000000001'),
    ('00000000-0000-0000-0001-000000000003', '00000000-0000-0000-0002-000000000002'),
    ('00000000-0000-0000-0001-000000000004', '00000000-0000-0000-0002-000000000002');
