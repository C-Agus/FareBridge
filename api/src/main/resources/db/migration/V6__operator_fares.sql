-- NET-05: each operator's flat fare per leg, with the date it takes effect. This is the first money in the
-- schema, so it sets the convention (NFR-03): a money column is a bigint whose name ends in _cents, and its
-- table has a currency column. MoneyColumnsTest checks every table for it.
CREATE TABLE operator_fares (
    operator_id    bigint NOT NULL,
    -- The first day the fare applies. It has no end date: it applies until the operator's next fare.
    effective_from date   NOT NULL,
    amount_cents   bigint NOT NULL,
    currency       text   NOT NULL,
    -- One fare per operator per date. Its index also finds the fare in force on a date.
    CONSTRAINT operator_fares_pkey PRIMARY KEY (operator_id, effective_from),
    CONSTRAINT operator_fares_operator_fkey FOREIGN KEY (operator_id) REFERENCES operators (id),
    -- Zero is allowed, for a free shuttle.
    CONSTRAINT operator_fares_amount_not_negative CHECK (amount_cents >= 0),
    CONSTRAINT operator_fares_currency_supported CHECK (currency = 'USD')
);
