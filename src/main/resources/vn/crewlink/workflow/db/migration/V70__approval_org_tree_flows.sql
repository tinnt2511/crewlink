-- Migration: V70__approval_org_tree_flows.sql
-- Module: workflow
-- Luồng duyệt "theo cây tổ chức": chuỗi người duyệt được chốt từng cấp khi nộp đơn và có thể leo thang.

ALTER TABLE approval_flows
    ADD COLUMN approver_source VARCHAR(20) NOT NULL DEFAULT 'FIXED',
    ADD COLUMN org_levels INTEGER,
    ADD COLUMN on_graph_failure VARCHAR(20),
    ADD COLUMN escalate_after_hours INTEGER,
    ADD CONSTRAINT chk_approval_flow_source CHECK (approver_source IN ('FIXED', 'ORG_TREE')),
    ADD CONSTRAINT chk_approval_flow_org CHECK (approver_source = 'FIXED'
        OR (org_levels BETWEEN 1 AND 10 AND on_graph_failure IN ('FALLBACK', 'REJECT'))),
    ADD CONSTRAINT chk_approval_flow_escalate CHECK (escalate_after_hours IS NULL OR escalate_after_hours > 0);

ALTER TABLE approval_requests
    ADD COLUMN approver_source VARCHAR(20) NOT NULL DEFAULT 'FIXED',
    ADD CONSTRAINT chk_approval_request_source CHECK (approver_source IN ('FIXED', 'ORG_TREE', 'FIXED_FALLBACK'));

-- Người duyệt từng cấp được chốt lúc nộp đơn (chỉ với request ORG_TREE).
-- approver_user_id là người được giao theo cây; assignee_user_id là người thực sự nhận việc (chính họ hoặc người được ủy quyền).
CREATE TABLE approval_request_steps (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES approval_requests (id),
    step_order INTEGER NOT NULL,
    org_unit_id UUID,
    approver_user_id UUID NOT NULL REFERENCES users (id),
    assignee_user_id UUID NOT NULL REFERENCES users (id),
    delegation_id UUID REFERENCES approval_delegations (id),
    assigned_at TIMESTAMPTZ NOT NULL,
    escalated_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_approval_request_step UNIQUE (request_id, step_order),
    CONSTRAINT chk_approval_request_step_order CHECK (step_order > 0)
);

-- Nhật ký append-only các lần leo thang vì quá hạn.
CREATE TABLE approval_escalations (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES approval_requests (id),
    from_step INTEGER NOT NULL,
    to_step INTEGER NOT NULL,
    from_assignee_user_id UUID NOT NULL REFERENCES users (id),
    to_assignee_user_id UUID NOT NULL REFERENCES users (id),
    escalated_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_approval_escalation_step UNIQUE (request_id, from_step)
);
CREATE INDEX idx_approval_request_steps_overdue ON approval_request_steps (assigned_at) WHERE escalated_at IS NULL;
