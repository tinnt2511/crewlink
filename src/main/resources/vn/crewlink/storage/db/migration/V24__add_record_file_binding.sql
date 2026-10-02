-- Migration: V24__add_record_file_binding.sql
-- Module: storage
-- Created: 2026-10-01 12:36:24

ALTER TABLE stored_files ADD COLUMN owner_module VARCHAR(80);
ALTER TABLE stored_files ADD COLUMN owner_record_id UUID;
ALTER TABLE stored_files ADD CONSTRAINT chk_file_owner_pair
	CHECK ((owner_module IS NULL) = (owner_record_id IS NULL));
ALTER TABLE stored_files DROP CONSTRAINT chk_stored_files_category;
ALTER TABLE stored_files ADD CONSTRAINT chk_stored_files_category
	CHECK (category IN ('AVATAR', 'DOCUMENT', 'CONTRACT', 'ID_CARD', 'MEDIA_IMAGE', 'MEDIA_VIDEO'));
CREATE INDEX ix_file_owner ON stored_files(tenant_id, owner_module, owner_record_id);
