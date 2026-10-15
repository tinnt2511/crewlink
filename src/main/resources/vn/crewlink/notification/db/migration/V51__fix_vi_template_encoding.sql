-- Migration: V51__fix_vi_template_encoding.sql
-- Module: notification
-- V47/V48 bị lưu sai mã hoá (UTF-8 bị đọc thành Latin-1 nên hiện "CÃ³ yÃªu cáº§u...").
-- Không sửa V47/V48 vì đã áp dụng (đổi file làm lệch checksum Flyway); sửa dữ liệu ở đây.
-- Body dung chr(36) de tranh Flyway placeholder.

UPDATE notification_template
SET title_template = 'Có yêu cầu duyệt mới',
    body_template = 'Loại ' || chr(36) || '{documentType}, cấp ' || chr(36) || '{currentStep}',
    updated_at = now()
WHERE id = 'a3400000-0000-0000-0000-000000000001' AND tenant_id IS NULL AND locale = 'vi';

UPDATE notification_template
SET title_template = 'Kết quả đơn nghỉ phép',
    body_template = 'Đơn ' || chr(36) || '{kind} ' || chr(36) || '{startDate}-' || chr(36) || '{endDate}: ' || chr(36) || '{outcome}',
    updated_at = now()
WHERE id = 'a3500000-0000-0000-0000-000000000001' AND tenant_id IS NULL AND locale = 'vi';
