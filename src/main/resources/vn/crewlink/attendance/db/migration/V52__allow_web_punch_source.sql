-- Migration: V52__allow_web_punch_source.sql
-- Module: attendance

-- Chấm công trên web (tự chấm hoặc chấm hộ) là nguồn WEB: không kiểm tra khoảng cách, người thao tác lưu ở actor_user_id.
ALTER TABLE attendance_punches DROP CONSTRAINT attendance_punches_source_check;
ALTER TABLE attendance_punches ADD CONSTRAINT attendance_punches_source_check
	CHECK (source IN ('GPS', 'FACE', 'WIFI', 'QR', 'DEVICE', 'MANUAL', 'WEB'));
