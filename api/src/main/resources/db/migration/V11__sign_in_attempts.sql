-- NFR-10: the sign-in attempts of the last half hour, to refuse more after too many failures. An attempt that
-- succeeds is deleted with the failures before it. What stays are failures, and attempts that are still being checked.
CREATE TABLE sign_in_attempts (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- SHA-256 of the address, which doesn't need to have an account. People sometimes type a password in that field.
    email_hash   bytea NOT NULL,
    attempted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT sign_in_attempts_email_is_hashed CHECK (octet_length(email_hash) = 32)
);

CREATE INDEX sign_in_attempts_by_email ON sign_in_attempts (email_hash, attempted_at);
CREATE INDEX sign_in_attempts_by_time ON sign_in_attempts (attempted_at);
