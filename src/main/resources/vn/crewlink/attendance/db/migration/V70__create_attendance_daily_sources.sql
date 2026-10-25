-- Migration: V70__create_attendance_daily_sources.sql
-- Module: attendance

-- Nguồn gốc (provenance) của từng ngày công: log/đơn/phân ca/điều chỉnh mà engine công thực sự dùng lúc tính.
-- Chỉ lưu khóa tham chiếu (không số phút, không số tiền); chi tiết hiển thị được nối từ bảng gốc lúc đọc.
-- ON DELETE CASCADE vì engine xóa dòng công ngày khi ngày không còn nguồn nào (DailyAttendanceService.recalculate).
CREATE TABLE attendance_daily_sources (
	daily_id UUID NOT NULL REFERENCES attendance_daily(id) ON DELETE CASCADE,
	source_type VARCHAR(12) NOT NULL CHECK (source_type IN ('PUNCH', 'LEAVE', 'EXPLANATION', 'ROSTER', 'MANUAL', 'VOID')),
	source_id UUID NOT NULL,
	-- MANUAL/VOID: log bị tác động (điều chỉnh có mã riêng, log là đối tượng của nó).
	related_id UUID,
	-- RECORDED: ghi tại thời điểm tính công; DERIVED: dựng lại sau này từ dữ liệu hiện có (backfill tháng chốt trước khi có bảng này).
	origin VARCHAR(10) NOT NULL CHECK (origin IN ('RECORDED', 'DERIVED')),
	PRIMARY KEY (daily_id, source_type, source_id)
);
-- Truy vấn ngược "nguồn này nuôi những ngày công nào".
CREATE INDEX ix_attendance_daily_sources_source ON attendance_daily_sources(source_type, source_id);
