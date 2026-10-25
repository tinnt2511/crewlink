-- Migration: V70__add_payslip_policy_sources.sql
-- Module: payroll
-- Nguồn gốc chính sách (loại -> chính sách thắng, cấp gán) dùng để tính phiếu lương (issue #87).

ALTER TABLE payroll_payslips ADD COLUMN policy_sources JSONB;
