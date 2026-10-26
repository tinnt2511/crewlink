-- Migration: V77__create_scheduled_job_runs.sql
-- Module: platform

-- Lịch sử chạy của các job @Scheduled. job_key = "TênClass.tênPhươngThức", không FK vì danh mục job nằm trong code.
-- Job chạy dày (khoảng cách < 5 phút) chỉ ghi các lần LỖI vào đây, lần thành công chỉ đếm trong bộ nhớ, để bảng không phình theo giây.
CREATE TABLE scheduled_job_runs (
	id UUID PRIMARY KEY,
	job_key VARCHAR(200) NOT NULL,
	status VARCHAR(12) NOT NULL CHECK (status IN ('RUNNING', 'SUCCESS', 'FAILED', 'INTERRUPTED')),
	started_at TIMESTAMPTZ NOT NULL,
	finished_at TIMESTAMPTZ,
	duration_ms BIGINT,
	error_message VARCHAR(1000),
	-- Máy chạy job, để thấy khi cùng một job chạy trùng trên nhiều instance (chưa có khóa phân tán).
	node VARCHAR(100) NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_scheduled_job_runs_job ON scheduled_job_runs(job_key, started_at DESC);
CREATE INDEX ix_scheduled_job_runs_started ON scheduled_job_runs(started_at DESC);
