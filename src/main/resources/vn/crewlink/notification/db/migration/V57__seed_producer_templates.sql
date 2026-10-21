-- Migration: V57__seed_producer_templates.sql
-- Module: notification
-- Seed template producer mục 11 (submit/approve). Body dùng chr(36) tránh Flyway placeholder.

INSERT INTO notification_template (
	id, tenant_id, code, channel_default, title_template, body_template,
	data_schema, locale, active, created_at, updated_at
) VALUES
	('a3600000-0000-0000-0000-000000000001', NULL, 'EXPLANATION_DECISION', 'IN_APP,PUSH,MAIL',
	 'Kết quả giải trình chấm công',
	 'Ngày ' || chr(36) || '{workDate}: ' || chr(36) || '{outcome}',
	 '["outcome","workDate"]'::jsonb, 'vi', true, now(), now()),
	('a3600000-0000-0000-0000-000000000002', NULL, 'EXPLANATION_DECISION', 'IN_APP,PUSH,MAIL',
	 'Attendance explanation decision',
	 'Date ' || chr(36) || '{workDate}: ' || chr(36) || '{outcome}',
	 '["outcome","workDate"]'::jsonb, 'en', true, now(), now()),

	('a3700000-0000-0000-0000-000000000001', NULL, 'TIMESHEET_AWAITING_MANAGER', 'IN_APP,PUSH,MAIL',
	 'Bảng công chờ quản lý xác nhận',
	 'Đơn vị ' || chr(36) || '{orgUnitName}, kỳ ' || chr(36) || '{period}',
	 '["orgUnitName","period"]'::jsonb, 'vi', true, now(), now()),
	('a3700000-0000-0000-0000-000000000002', NULL, 'TIMESHEET_AWAITING_MANAGER', 'IN_APP,PUSH,MAIL',
	 'Timesheet awaiting manager confirmation',
	 'Unit ' || chr(36) || '{orgUnitName}, period ' || chr(36) || '{period}',
	 '["orgUnitName","period"]'::jsonb, 'en', true, now(), now()),

	('a3800000-0000-0000-0000-000000000001', NULL, 'TIMESHEET_RETURNED', 'IN_APP,PUSH,MAIL',
	 'Bảng công bị trả về',
	 'Đơn vị ' || chr(36) || '{orgUnitName}, kỳ ' || chr(36) || '{period}: ' || chr(36) || '{reason}',
	 '["orgUnitName","period","reason"]'::jsonb, 'vi', true, now(), now()),
	('a3800000-0000-0000-0000-000000000002', NULL, 'TIMESHEET_RETURNED', 'IN_APP,PUSH,MAIL',
	 'Timesheet returned',
	 'Unit ' || chr(36) || '{orgUnitName}, period ' || chr(36) || '{period}: ' || chr(36) || '{reason}',
	 '["orgUnitName","period","reason"]'::jsonb, 'en', true, now(), now()),

	('a3900000-0000-0000-0000-000000000001', NULL, 'DISPUTE_SUBMITTED', 'IN_APP,PUSH,MAIL',
	 'Có khiếu nại công mới',
	 'NV ' || chr(36) || '{employeeCode}, ngày ' || chr(36) || '{workDate}',
	 '["workDate","employeeCode"]'::jsonb, 'vi', true, now(), now()),
	('a3900000-0000-0000-0000-000000000002', NULL, 'DISPUTE_SUBMITTED', 'IN_APP,PUSH,MAIL',
	 'New timesheet dispute',
	 'Employee ' || chr(36) || '{employeeCode}, date ' || chr(36) || '{workDate}',
	 '["workDate","employeeCode"]'::jsonb, 'en', true, now(), now()),

	('a3a00000-0000-0000-0000-000000000001', NULL, 'DISPUTE_RESOLVED', 'IN_APP,PUSH,MAIL',
	 'Kết quả khiếu nại công',
	 'Ngày ' || chr(36) || '{workDate}: ' || chr(36) || '{outcome}',
	 '["workDate","outcome"]'::jsonb, 'vi', true, now(), now()),
	('a3a00000-0000-0000-0000-000000000002', NULL, 'DISPUTE_RESOLVED', 'IN_APP,PUSH,MAIL',
	 'Timesheet dispute resolved',
	 'Date ' || chr(36) || '{workDate}: ' || chr(36) || '{outcome}',
	 '["workDate","outcome"]'::jsonb, 'en', true, now(), now()),

	('a3b00000-0000-0000-0000-000000000001', NULL, 'SIGNATURE_REQUESTED', 'IN_APP,PUSH,MAIL',
	 'Có yêu cầu ký hợp đồng',
	 'Bạn có yêu cầu ký hợp đồng mới',
	 '[]'::jsonb, 'vi', true, now(), now()),
	('a3b00000-0000-0000-0000-000000000002', NULL, 'SIGNATURE_REQUESTED', 'IN_APP,PUSH,MAIL',
	 'Contract signature requested',
	 'You have a new contract signature request',
	 '[]'::jsonb, 'en', true, now(), now()),

	('a3c00000-0000-0000-0000-000000000001', NULL, 'CONTRACT_SIGNED', 'IN_APP,PUSH,MAIL',
	 'Hợp đồng đã được ký',
	 'Hợp đồng đã hoàn tất chữ ký',
	 '[]'::jsonb, 'vi', true, now(), now()),
	('a3c00000-0000-0000-0000-000000000002', NULL, 'CONTRACT_SIGNED', 'IN_APP,PUSH,MAIL',
	 'Contract signed',
	 'The contract has been signed',
	 '[]'::jsonb, 'en', true, now(), now()),

	('a3d00000-0000-0000-0000-000000000001', NULL, 'DELEGATION_GRANTED', 'IN_APP,PUSH,MAIL',
	 'Bạn được ủy quyền duyệt',
	 'Từ ' || chr(36) || '{fromDate} đến ' || chr(36) || '{toDate}',
	 '["fromDate","toDate"]'::jsonb, 'vi', true, now(), now()),
	('a3d00000-0000-0000-0000-000000000002', NULL, 'DELEGATION_GRANTED', 'IN_APP,PUSH,MAIL',
	 'Approval delegation granted',
	 'From ' || chr(36) || '{fromDate} to ' || chr(36) || '{toDate}',
	 '["fromDate","toDate"]'::jsonb, 'en', true, now(), now());
