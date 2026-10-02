-- Migration: V21__create_approval_workflows.sql
-- Module: workflow
-- Created: 2026-10-01 12:08:26

CREATE TABLE approval_flows (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    document_type VARCHAR(80) NOT NULL,
    version INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    effective_from DATE,
    effective_to DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_approval_flow_version UNIQUE (tenant_id, document_type, version),
    CONSTRAINT chk_approval_flow_status CHECK (status IN ('DRAFT', 'ACTIVE', 'RETIRED')),
    CONSTRAINT chk_approval_flow_dates CHECK (effective_to IS NULL OR effective_to > effective_from),
    CONSTRAINT chk_approval_flow_activation CHECK ((status = 'DRAFT' AND effective_from IS NULL) OR (status <> 'DRAFT' AND effective_from IS NOT NULL)),
    CONSTRAINT excl_approval_flow_period EXCLUDE USING gist (
        tenant_id WITH =, document_type WITH =,
        daterange(effective_from, effective_to, '[)') WITH &&
    ) WHERE (effective_from IS NOT NULL)
);

CREATE TABLE approval_steps (
    id UUID PRIMARY KEY,
    flow_id UUID NOT NULL REFERENCES approval_flows (id),
    step_order INTEGER NOT NULL,
    approver_user_id UUID NOT NULL REFERENCES users (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_approval_step_order UNIQUE (flow_id, step_order),
    CONSTRAINT chk_approval_step_order CHECK (step_order > 0)
);

CREATE TABLE approval_requests (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    flow_id UUID NOT NULL REFERENCES approval_flows (id),
    document_type VARCHAR(80) NOT NULL,
    document_id UUID NOT NULL,
    requester_user_id UUID NOT NULL REFERENCES users (id),
    current_step INTEGER NOT NULL DEFAULT 1,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_approval_request_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT chk_approval_request_step CHECK (current_step > 0)
);
CREATE UNIQUE INDEX uq_pending_approval_document ON approval_requests (tenant_id, document_type, document_id)
    WHERE status = 'PENDING';

CREATE TABLE approval_delegations (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants (id),
    principal_user_id UUID NOT NULL REFERENCES users (id),
    delegate_user_id UUID NOT NULL REFERENCES users (id),
    effective_from DATE NOT NULL,
    effective_to DATE,
    reason VARCHAR(500),
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_approval_delegation_users CHECK (principal_user_id <> delegate_user_id),
    CONSTRAINT chk_approval_delegation_dates CHECK (effective_to IS NULL OR effective_to > effective_from),
    CONSTRAINT excl_approval_delegation_period EXCLUDE USING gist (
        tenant_id WITH =, principal_user_id WITH =,
        daterange(effective_from, effective_to, '[)') WITH &&
    ) WHERE (revoked_at IS NULL)
);

CREATE TABLE approval_decisions (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES approval_requests (id),
    step_order INTEGER NOT NULL,
    approver_user_id UUID NOT NULL REFERENCES users (id),
    actor_user_id UUID NOT NULL REFERENCES users (id),
    delegation_id UUID REFERENCES approval_delegations (id),
    decision VARCHAR(20) NOT NULL,
    comment VARCHAR(2000),
    decided_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_approval_decision_step UNIQUE (request_id, step_order),
    CONSTRAINT chk_approval_decision CHECK (decision IN ('APPROVED', 'REJECTED'))
);
CREATE INDEX idx_approval_requests_tenant_status ON approval_requests (tenant_id, status, created_at DESC);
CREATE INDEX idx_approval_decisions_request ON approval_decisions (request_id, step_order);
