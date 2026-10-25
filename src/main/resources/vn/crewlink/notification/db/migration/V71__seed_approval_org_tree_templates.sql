-- Module: notification. Template cho luồng duyệt theo cây tổ chức: leo thang quá hạn và quay về luồng cấu hình cứng.
-- Body dùng chr(36) tránh Flyway placeholder.
INSERT INTO notification_template (
	id, tenant_id, code, channel_default, title_template, body_template,
	data_schema, locale, active, created_at, updated_at
) VALUES
	('a7100000-0000-0000-0000-000000000001', NULL, 'APPROVAL_ESCALATED', 'IN_APP,PUSH',
	 'Yêu cầu duyệt đã được chuyển lên cấp trên',
	 'Loại ' || chr(36) || '{documentType}: quá ' || chr(36) || '{hours} giờ chưa duyệt, đã chuyển lên cấp ' || chr(36) || '{currentStep}',
	 '["documentType","hours","currentStep"]'::jsonb, 'vi', true, now(), now()),
	('a7100000-0000-0000-0000-000000000002', NULL, 'APPROVAL_ESCALATED', 'IN_APP,PUSH',
	 'Approval request escalated',
	 'Type ' || chr(36) || '{documentType}: not approved within ' || chr(36) || '{hours} hours, escalated to step ' || chr(36) || '{currentStep}',
	 '["documentType","hours","currentStep"]'::jsonb, 'en', true, now(), now()),
	('a7100000-0000-0000-0000-000000000003', NULL, 'APPROVAL_CHAIN_FALLBACK', 'IN_APP,PUSH',
	 'Yêu cầu duyệt dùng luồng cấu hình cố định',
	 'Loại ' || chr(36) || '{documentType}: không tra được người duyệt theo cây tổ chức nên đơn đi theo luồng duyệt cố định',
	 '["documentType"]'::jsonb, 'vi', true, now(), now()),
	('a7100000-0000-0000-0000-000000000004', NULL, 'APPROVAL_CHAIN_FALLBACK', 'IN_APP,PUSH',
	 'Approval request uses the fixed flow',
	 'Type ' || chr(36) || '{documentType}: approvers could not be resolved from the org tree, the fixed approval flow is used',
	 '["documentType"]'::jsonb, 'en', true, now(), now());
