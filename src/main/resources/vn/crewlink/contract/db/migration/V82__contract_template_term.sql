-- Migration: V82__contract_template_term.sql
-- Module: contract
-- Mẫu hợp đồng có xác định thời hạn (số tháng): hợp đồng tạo từ mẫu tự tính ngày hết hạn khi không nhập.
ALTER TABLE contract_templates ADD COLUMN term_months INTEGER CHECK (term_months IS NULL OR term_months BETWEEN 1 AND 120);
