-- Migration: V32__create_api_request_logs.sql
-- Module: platform
-- Created: 2026-10-09 11:24:37

-- Nhật ký truy vết request API của client (request tracing). Chỉ lưu metadata
-- (method, path, status, thời gian xử lý, user) — KHÔNG lưu query string,
-- header Authorization hay body để tránh lộ dữ liệu nhạy cảm/PII.
-- user_id không khai báo FK sang users: platform không phụ thuộc iam và log
-- cần giữ nguyên kể cả khi tài khoản bị xoá.
CREATE TABLE api_request_logs (
	id UUID PRIMARY KEY,
	trace_id VARCHAR(64) NOT NULL,
	http_method VARCHAR(10) NOT NULL,
	path VARCHAR(500) NOT NULL,
	status INTEGER NOT NULL,
	duration_ms BIGINT NOT NULL,
	user_id UUID,
	client_ip VARCHAR(64),
	user_agent VARCHAR(255),
	occurred_at TIMESTAMPTZ NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_api_request_logs_occurred ON api_request_logs(occurred_at DESC);
CREATE INDEX ix_api_request_logs_trace ON api_request_logs(trace_id);
CREATE INDEX ix_api_request_logs_user ON api_request_logs(user_id, occurred_at DESC);
