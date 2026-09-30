-- Module Storage: Lưu trữ metadata tệp tin, ảnh, video (bảo mật đa tenant)
CREATE TABLE stored_files (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    object_key VARCHAR(500) NOT NULL UNIQUE,
    filename VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL,
    access_type VARCHAR(30) NOT NULL DEFAULT 'PUBLIC_READ',
    category VARCHAR(30) NOT NULL DEFAULT 'DOCUMENT',
    thumbnail_key VARCHAR(500),
    storage_type VARCHAR(20) NOT NULL DEFAULT 'LOCAL',
    status VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE',
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_stored_files_access_type CHECK (access_type IN ('PUBLIC_READ', 'PROTECTED', 'PRIVATE_SIGNED')),
    CONSTRAINT chk_stored_files_category CHECK (category IN ('AVATAR', 'DOCUMENT', 'CONTRACT', 'MEDIA_IMAGE', 'MEDIA_VIDEO')),
    CONSTRAINT chk_stored_files_status CHECK (status IN ('PENDING_UPLOAD', 'AVAILABLE', 'FAILED', 'DELETED'))
);

CREATE INDEX idx_stored_files_tenant_category ON stored_files (tenant_id, category, status);
CREATE INDEX idx_stored_files_created_at ON stored_files (created_at);
