-- Migration: V23__create_audit_entries.sql
-- Module: audit
-- Created: 2026-10-01 12:33:43

CREATE TABLE audit_entries (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	aggregate_type VARCHAR(80) NOT NULL,
	aggregate_id UUID NOT NULL,
	action VARCHAR(40) NOT NULL,
	changed_fields TEXT NOT NULL,
	actor_user_id UUID REFERENCES users(id),
	occurred_at TIMESTAMPTZ NOT NULL,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_audit_aggregate ON audit_entries(tenant_id, aggregate_type, aggregate_id, occurred_at DESC);
CREATE FUNCTION reject_audit_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'audit_entries are append-only'; END; $$;
CREATE TRIGGER audit_immutable BEFORE UPDATE OR DELETE ON audit_entries
FOR EACH ROW EXECUTE FUNCTION reject_audit_mutation();
