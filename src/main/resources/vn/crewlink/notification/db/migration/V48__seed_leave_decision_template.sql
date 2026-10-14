-- Migration: V48__seed_leave_decision_template.sql (was V35)
-- Module: notification
-- Seed template LEAVE_DECISION (bao nguoi gui khi duyet/tu choi don phep).
-- Body dung chr(36) de tranh Flyway placeholder.

INSERT INTO notification_template (
	id, tenant_id, code, channel_default, title_template, body_template,
	data_schema, locale, active, created_at, updated_at
) VALUES
	('a3500000-0000-0000-0000-000000000001', NULL, 'LEAVE_DECISION', 'IN_APP,PUSH,MAIL',
	 'Káº¿t quáº£ Ä‘Æ¡n nghá»‰ phÃ©p',
	 'ÄÆ¡n ' || chr(36) || '{kind} ' || chr(36) || '{startDate}-' || chr(36) || '{endDate}: ' || chr(36) || '{outcome}',
	 '["outcome","kind","startDate","endDate"]'::jsonb, 'vi', true, now(), now()),
	('a3500000-0000-0000-0000-000000000002', NULL, 'LEAVE_DECISION', 'IN_APP,PUSH,MAIL',
	 'Leave request decision',
	 'Request ' || chr(36) || '{kind} ' || chr(36) || '{startDate}-' || chr(36) || '{endDate}: ' || chr(36) || '{outcome}',
	 '["outcome","kind","startDate","endDate"]'::jsonb, 'en', true, now(), now());
