CREATE TABLE roster_swap_cycles (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL,
    proposer_employee_id uuid NOT NULL,
    status varchar(20) NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    resolved_at timestamptz,
    reason text,
    CONSTRAINT roster_swap_cycles_status_ck CHECK (status IN ('PROPOSED','ACCEPTED','REJECTED','EXPIRED','CANCELLED'))
);
CREATE INDEX roster_swap_cycles_tenant_created_idx ON roster_swap_cycles (tenant_id, created_at DESC);

CREATE TABLE roster_swap_cycle_steps (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    cycle_id uuid NOT NULL REFERENCES roster_swap_cycles(id) ON DELETE CASCADE,
    sequence_no integer NOT NULL,
    employee_id uuid NOT NULL,
    gives_slot_id uuid NOT NULL,
    receives_slot_id uuid NOT NULL,
    UNIQUE (cycle_id, sequence_no),
    UNIQUE (cycle_id, employee_id),
    UNIQUE (cycle_id, gives_slot_id)
);

CREATE TABLE roster_swap_cycle_participants (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    cycle_id uuid NOT NULL REFERENCES roster_swap_cycles(id) ON DELETE CASCADE,
    employee_id uuid NOT NULL,
    status varchar(20) NOT NULL,
    responded_at timestamptz,
    reason text,
    UNIQUE (cycle_id, employee_id),
    CONSTRAINT roster_swap_cycle_participant_status_ck CHECK (status IN ('PENDING','ACCEPTED','REJECTED'))
);
