-- Migration: V83__org_unit_versions_graph_query_indexes.sql
-- Module: organization
-- Truy vấn cây tổ chức của module graph (phạm vi dữ liệu, chuỗi người duyệt) chạy CTE đệ quy trực tiếp trên Postgres:
-- đi xuống theo parent_id và tìm các đơn vị theo trưởng đơn vị.
CREATE INDEX IF NOT EXISTS idx_org_unit_versions_parent ON org_unit_versions (parent_id) WHERE parent_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_org_unit_versions_head ON org_unit_versions (head_employee_id) WHERE head_employee_id IS NOT NULL;
