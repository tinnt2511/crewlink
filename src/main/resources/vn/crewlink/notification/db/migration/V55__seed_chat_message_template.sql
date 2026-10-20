-- Migration: V55__seed_chat_message_template.sql
-- Module: notification
-- Seed template CHAT_MESSAGE (báo người nhận có tin nhắn chat mới).
-- Chỉ PUSH: chat đã có danh sách hội thoại + số tin chưa đọc riêng, ghi vào chuông IN_APP sẽ làm ngập inbox.
-- Body dùng chr(36) để tránh Flyway placeholder.
-- ID dải a3f00000: a340/a350 đã có trên main, a360–a3d0 thuộc V53__seed_producer_templates (PR #72).

INSERT INTO notification_template (
	id, tenant_id, code, channel_default, title_template, body_template,
	data_schema, locale, active, created_at, updated_at
) VALUES
	('a3f00000-0000-0000-0000-000000000001', NULL, 'CHAT_MESSAGE', 'PUSH',
	 chr(36) || '{senderName}',
	 chr(36) || '{preview}',
	 '["senderName","preview"]'::jsonb, 'vi', true, now(), now()),
	('a3f00000-0000-0000-0000-000000000002', NULL, 'CHAT_MESSAGE', 'PUSH',
	 chr(36) || '{senderName}',
	 chr(36) || '{preview}',
	 '["senderName","preview"]'::jsonb, 'en', true, now(), now());
