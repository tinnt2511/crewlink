-- Một hồ sơ nhân viên chỉ được gắn với tối đa một tài khoản IAM.
CREATE UNIQUE INDEX uq_users_employee_id
	ON users (employee_id)
	WHERE employee_id IS NOT NULL;
