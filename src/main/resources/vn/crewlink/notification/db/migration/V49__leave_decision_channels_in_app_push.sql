-- Migration: V49__leave_decision_channels_in_app_push.sql (was V36)
-- Module: notification
-- MAIL trong channel_default chan IN_APP khi Firebase tat (failMail return som).
-- Dom LEAVE_DECISION ve IN_APP,PUSH (cung TASK_ASSIGNED) de chuong web hoat dong.

UPDATE notification_template
SET channel_default = 'IN_APP,PUSH', updated_at = now()
WHERE code = 'LEAVE_DECISION' AND tenant_id IS NULL;
