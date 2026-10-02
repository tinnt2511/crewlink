-- Migration: V17__create_emergency_contacts.sql
-- Module: employee
-- Created: 2026-10-01 11:48:00
CREATE TABLE employee_emergency_contacts (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL REFERENCES employees (id),
    full_name VARCHAR(255) NOT NULL,
    relationship VARCHAR(100) NOT NULL,
    phone VARCHAR(30) NOT NULL,
    alternate_phone VARCHAR(30),
    notes VARCHAR(500),
    is_primary BOOLEAN NOT NULL DEFAULT false,
    archived_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_emergency_contacts_active_primary ON employee_emergency_contacts (employee_id)
    WHERE is_primary AND archived_at IS NULL;
CREATE INDEX idx_emergency_contacts_active_employee ON employee_emergency_contacts (employee_id, created_at)
    WHERE archived_at IS NULL;
