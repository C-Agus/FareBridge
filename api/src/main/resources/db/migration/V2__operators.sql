-- NET-01: transit operators and the transport modes each one runs.
CREATE TABLE operators (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name          text NOT NULL,
    contact_email text NOT NULL,
    status        text NOT NULL DEFAULT 'ACTIVE',
    CONSTRAINT operators_name_not_blank CHECK (btrim(name, E' \t\r\n') <> ''),
    CONSTRAINT operators_contact_email_shape CHECK (contact_email ~ '^[^@[:space:]]+@[^@[:space:]]+$'),
    CONSTRAINT operators_status_known CHECK (status IN ('ACTIVE', 'SUSPENDED'))
);

-- One row per mode, so that a route can reference the exact (operator, mode) pair (NET-03).
-- That every operator has at least one mode is checked in Java: a CHECK can't look at other rows.
CREATE TABLE operator_modes (
    operator_id bigint NOT NULL,
    mode        text   NOT NULL,
    CONSTRAINT operator_modes_pkey PRIMARY KEY (operator_id, mode),
    CONSTRAINT operator_modes_operator_fkey FOREIGN KEY (operator_id) REFERENCES operators (id),
    -- The fixed list of modes. To add one, replace this constraint in a new migration and update
    -- TransportMode.java.
    CONSTRAINT operator_modes_mode_known CHECK (mode IN ('BUS', 'SHUTTLE', 'VAN'))
);
