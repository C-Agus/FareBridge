-- NET-02: an optional short description, which tells apart stops with the same name (D17).
ALTER TABLE stops
    ADD COLUMN description text,
    -- No description is always NULL, never blank. Spaces at the ends are invisible, so they can't be what
    -- makes two descriptions different.
    ADD CONSTRAINT stops_description_trimmed CHECK (
        description <> '' AND description = btrim(description, E' \t\r\n')),
    -- Normally NULLs count as different from each other. NULLS NOT DISTINCT also rejects a second stop
    -- with the same name when neither has a description.
    ADD CONSTRAINT stops_name_and_description_key UNIQUE NULLS NOT DISTINCT (name, description);
