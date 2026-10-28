-- Migration: V81__shift_pattern_active.sql
-- Module: attendance
-- Cho phép ngừng dùng mẫu ca (không xóa để giữ lịch sử công): ca ngừng dùng không xếp lịch mới được.
ALTER TABLE attendance_shift_patterns ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE;
