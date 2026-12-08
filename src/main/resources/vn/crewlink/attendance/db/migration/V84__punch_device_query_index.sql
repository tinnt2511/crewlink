-- Migration: V84__punch_device_query_index.sql
-- Module: attendance
-- Phát hiện chấm hộ và tra thiết bị dùng chung đọc thẳng log chấm công theo (công ty, thiết bị, thời điểm).
CREATE INDEX IF NOT EXISTS ix_attendance_punches_device ON attendance_punches (tenant_id, device_id, occurred_at) WHERE device_id IS NOT NULL;
