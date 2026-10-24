-- Migration: V65__add_assignment_cancellation_audit.sql
-- Module: employee
-- Created: 2026-10-24 15:07:36

ALTER TABLE employee_assignments
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN canceled_at TIMESTAMPTZ,
    ADD COLUMN canceled_by UUID,
    ADD COLUMN cancellation_reason VARCHAR(500);

ALTER TABLE employee_assignments
    DROP CONSTRAINT excl_employee_assignments_no_overlap;

ALTER TABLE employee_assignments
    ADD CONSTRAINT excl_employee_assignments_no_overlap
    EXCLUDE USING gist (
        employee_id WITH =,
        daterange(effective_from, effective_to, '[)') WITH &&
    )
    WHERE (status = 'ACTIVE');
