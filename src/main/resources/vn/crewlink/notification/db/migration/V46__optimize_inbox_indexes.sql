-- Migration: V46__optimize_inbox_indexes.sql (was V33)
-- Module: notification
-- Partial indexes khá»›p query inbox (tenant + user + IN_APP + read_at) + ORDER BY processed_at DESC

DROP INDEX IF EXISTS idx_notification_history_inbox;

CREATE INDEX IF NOT EXISTS idx_nh_inbox_all
	ON notification_history (tenant_id, recipient_user_id, processed_at DESC)
	WHERE jsonb_exists(channels_result, 'IN_APP');

CREATE INDEX IF NOT EXISTS idx_nh_inbox_unread
	ON notification_history (tenant_id, recipient_user_id, processed_at DESC)
	WHERE jsonb_exists(channels_result, 'IN_APP') AND read_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_nh_inbox_read
	ON notification_history (tenant_id, recipient_user_id, processed_at DESC)
	WHERE jsonb_exists(channels_result, 'IN_APP') AND read_at IS NOT NULL;
