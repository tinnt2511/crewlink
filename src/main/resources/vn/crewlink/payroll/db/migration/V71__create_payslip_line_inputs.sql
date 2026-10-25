-- Migration: V71__create_payslip_line_inputs.sql
-- Module: payroll

-- Hồ sơ lương và tham số pháp lý mà engine lương thực sự dùng cho từng dòng phiếu lương (truy vết "Vì sao?").
-- Chỉ lưu khóa tham chiếu và tên biến/hàm công thức đã dùng, không lưu số tiền hay giá trị (giá trị nằm ở payroll_payslip_lines.inputs).
-- ON DELETE CASCADE vì tính lại kỳ chưa khóa xóa dòng phiếu lương bằng bulk delete.
CREATE TABLE payroll_payslip_line_inputs (
	line_id UUID NOT NULL REFERENCES payroll_payslip_lines(id) ON DELETE CASCADE,
	ref_type VARCHAR(16) NOT NULL CHECK (ref_type IN ('SALARY_RECORD', 'LEGAL_PARAMETER')),
	ref_id UUID NOT NULL,
	-- Biến công thức (luong_cb, tl_bhxh_nv...) hoặc hàm (THUE_LUY_TIEN) đã lấy đầu vào này.
	variable VARCHAR(60) NOT NULL,
	PRIMARY KEY (line_id, ref_type, ref_id, variable)
);
-- Truy vấn ngược "bản ghi lương/tham số này ảnh hưởng dòng lương nào".
CREATE INDEX ix_payroll_payslip_line_inputs_ref ON payroll_payslip_line_inputs(ref_type, ref_id);
