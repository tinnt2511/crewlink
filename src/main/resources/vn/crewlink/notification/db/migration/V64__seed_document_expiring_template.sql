-- Module: notification. Template nhắc hồ sơ công ty sắp hết hạn. Body dùng chr(36) tránh Flyway placeholder.
INSERT INTO notification_template (
	id, tenant_id, code, channel_default, title_template, body_template,
	data_schema, locale, active, created_at, updated_at
) VALUES
	('a3e00000-0000-0000-0000-000000000001', NULL, 'DOCUMENT_EXPIRING', 'IN_APP,PUSH,MAIL',
	 'Hồ sơ sắp hết hạn',
	 chr(36) || '{title}' || ' còn ' || chr(36) || '{daysLeft}' || ' ngày là hết hiệu lực',
	 '["title","daysLeft"]'::jsonb, 'vi', true, now(), now()),
	('a3e00000-0000-0000-0000-000000000002', NULL, 'DOCUMENT_EXPIRING', 'IN_APP,PUSH,MAIL',
	 'Document expiring soon',
	 chr(36) || '{title}' || ' expires in ' || chr(36) || '{daysLeft}' || ' days',
	 '["title","daysLeft"]'::jsonb, 'en', true, now(), now());
