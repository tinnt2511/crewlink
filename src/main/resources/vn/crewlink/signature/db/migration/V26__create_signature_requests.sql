-- Migration: V26__create_signature_requests.sql
-- Module: signature
-- Created: 2026-10-01 12:43:53

CREATE TABLE signature_requests (
	id UUID PRIMARY KEY,
	tenant_id UUID NOT NULL REFERENCES tenants(id),
	document_type VARCHAR(80) NOT NULL,
	document_id UUID NOT NULL,
	unsigned_file_id UUID NOT NULL REFERENCES stored_files(id),
	signed_file_id UUID REFERENCES stored_files(id),
	signer_user_id UUID NOT NULL REFERENCES users(id),
	provider_code VARCHAR(80) NOT NULL,
	provider_ref VARCHAR(255) NOT NULL,
	unsigned_sha256 VARCHAR(64) NOT NULL,
	signed_sha256 VARCHAR(64),
	status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED')),
	completed_at TIMESTAMPTZ,
	created_at TIMESTAMPTZ NOT NULL,
	updated_at TIMESTAMPTZ NOT NULL,
	CONSTRAINT uq_signature_provider_ref UNIQUE (provider_code, provider_ref),
	CONSTRAINT ck_signature_completion CHECK ((status = 'COMPLETED') =
		(signed_file_id IS NOT NULL AND signed_sha256 IS NOT NULL AND completed_at IS NOT NULL))
);
CREATE UNIQUE INDEX uq_signature_pending ON signature_requests(tenant_id, document_type, document_id)
	WHERE status = 'PENDING';
