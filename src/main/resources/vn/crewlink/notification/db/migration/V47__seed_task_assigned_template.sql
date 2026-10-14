-- Migration: V47__seed_task_assigned_template.sql (was V34)
-- Module: notification
-- Seed template he thong TASK_ASSIGNED (workflow giao viec duyet).
-- Body dung chr(36) de tranh Flyway placeholder.

INSERT INTO notification_template (
	id, tenant_id, code, channel_default, title_template, body_template,
	data_schema, locale, active, created_at, updated_at
) VALUES
	('a3400000-0000-0000-0000-000000000001', NULL, 'TASK_ASSIGNED', 'IN_APP,PUSH',
	 'CÃ³ yÃªu cáº§u duyá»‡t má»›i',
	 'Loáº¡i ' || chr(36) || '{documentType}, cáº¥p ' || chr(36) || '{currentStep}',
	 '["documentType","currentStep"]'::jsonb, 'vi', true, now(), now()),
	('a3400000-0000-0000-0000-000000000002', NULL, 'TASK_ASSIGNED', 'IN_APP,PUSH',
	 'New approval task',
	 'Type ' || chr(36) || '{documentType}, step ' || chr(36) || '{currentStep}',
	 '["documentType","currentStep"]'::jsonb, 'en', true, now(), now());
