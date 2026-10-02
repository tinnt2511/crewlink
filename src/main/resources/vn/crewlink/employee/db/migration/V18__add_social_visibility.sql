-- Migration: V18__add_social_visibility.sql
-- Module: employee
-- Created: 2026-10-01 11:48:03
ALTER TABLE employees
    ADD COLUMN social_phone_visible BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN social_email_visible BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN social_birth_date_visible BOOLEAN NOT NULL DEFAULT false;
