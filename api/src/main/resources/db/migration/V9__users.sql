-- ACC-01, ACC-03 and NFR-01: one account per person, with one role.
CREATE TABLE users (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name          text NOT NULL,
    email         text NOT NULL,
    password_hash text NOT NULL,
    role          text NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT users_name_not_blank CHECK (btrim(name, E' \t\r\n') <> ''),
    CONSTRAINT users_name_length CHECK (char_length(name) <= 200),
    CONSTRAINT users_email_shape CHECK (email ~ '^[^@[:space:]]+@[^@[:space:]]+$'),
    -- The longest address that email can deliver to.
    CONSTRAINT users_email_length CHECK (char_length(email) <= 254),
    -- With the next one, the same address in other capitals can't get a second account.
    CONSTRAINT users_email_lower_case CHECK (email = lower(email)),
    CONSTRAINT users_email_key UNIQUE (email),
    -- Refuses a password that was saved without hashing it. The text after this prefix has the settings and the salt.
    CONSTRAINT users_password_is_hashed CHECK (password_hash LIKE '$argon2id$v=%$%$%$%'),
    -- Role.java has the same list.
    CONSTRAINT users_role_known CHECK (role IN ('RIDER', 'OPERATOR_STAFF', 'PLATFORM_ADMIN'))
);
