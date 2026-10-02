-- Migration: V27__add_signed_contract_file.sql
-- Module: contract
-- Created: 2026-10-01 12:45:37

ALTER TABLE contract_documents ADD COLUMN signed_file_id UUID REFERENCES stored_files(id);
