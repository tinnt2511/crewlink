-- Module document: nhóm hồ sơ theo công ty, tài liệu có phiên bản tệp, vòng đời hiệu lực và nhắc hạn.
CREATE TABLE document_groups (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    code varchar(50) NOT NULL,
    name varchar(255) NOT NULL,
    sort_order integer NOT NULL DEFAULT 0,
    parent_id uuid REFERENCES document_groups (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, code)
);

CREATE TABLE company_documents (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    group_id uuid NOT NULL REFERENCES document_groups (id),
    title varchar(255) NOT NULL,
    doc_type varchar(100),
    owner_user_id uuid,
    status varchar(20) NOT NULL DEFAULT 'DRAFT',
    effective_from date,
    effective_to date,
    supersedes_id uuid REFERENCES company_documents (id),
    confidential boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_company_documents_status CHECK (status IN ('DRAFT', 'ACTIVE', 'EXPIRED', 'SUPERSEDED', 'ARCHIVED')),
    CONSTRAINT ck_company_documents_period CHECK (effective_to IS NULL OR effective_from IS NULL OR effective_to >= effective_from)
);
CREATE INDEX ix_company_documents_tenant_group ON company_documents (tenant_id, group_id, status);
CREATE INDEX ix_company_documents_expiry ON company_documents (status, effective_to);

CREATE TABLE company_document_files (
    id uuid PRIMARY KEY,
    document_id uuid NOT NULL REFERENCES company_documents (id),
    file_id uuid NOT NULL,
    version_no integer NOT NULL,
    filename varchar(255) NOT NULL,
    uploaded_by uuid,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (document_id, version_no)
);

CREATE TABLE document_reminders (
    document_id uuid NOT NULL REFERENCES company_documents (id),
    days_before integer NOT NULL,
    sent_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (document_id, days_before)
);
