-- Migration: V50__mail_channels_task_and_leave.sql (was V37)
-- Module: notification
-- Bat MAIL cho TASK_ASSIGNED + LEAVE_DECISION. Dispatcher soft-skip khi Firebase tat.

UPDATE notification_template
SET channel_default = 'IN_APP,PUSH,MAIL', updated_at = now()
WHERE code IN ('TASK_ASSIGNED', 'LEAVE_DECISION') AND tenant_id IS NULL;
