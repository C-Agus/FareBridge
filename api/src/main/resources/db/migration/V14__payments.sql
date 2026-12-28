-- BKG-02 and BKG-04: how a booking is paid for. No endpoint could make bookings before this, so there are none to fill in.
ALTER TABLE bookings
    -- What the rider shows when boarding. Random, so that it doesn't tell how many bookings there are.
    ADD COLUMN reference text NOT NULL,
    -- PENDING while the rider is being charged. Only a CONFIRMED booking was sold, so everything else must skip the others.
    ADD COLUMN status text NOT NULL,
    -- Chosen by the client when checkout opens, and the same in every attempt to pay for it.
    ADD COLUMN checkout_id uuid NOT NULL,
    -- SHA-256 of what the rider saw and agreed to. A repeat with another one isn't a repeat.
    ADD COLUMN checkout_fingerprint text NOT NULL,
    -- Our name for the charge at the payment provider. Saved before the charge, so that a charge can always be found again.
    -- Random and not the ID, because a database restored from a backup would use the same IDs again.
    ADD COLUMN charge_key uuid NOT NULL DEFAULT gen_random_uuid(),
    ADD CONSTRAINT bookings_reference_key UNIQUE (reference),
    -- No characters that look alike: 0 and O, 1, I and L, U and V.
    ADD CONSTRAINT bookings_reference_shape CHECK (reference ~ '^[2-9A-HJKMNP-TV-Z]{8}$'),
    ADD CONSTRAINT bookings_status_known CHECK (status IN ('PENDING', 'CONFIRMED')),
    -- One booking per checkout, whatever the API does. Its index also finds a rider's bookings.
    ADD CONSTRAINT bookings_checkout_key UNIQUE (rider_id, checkout_id),
    ADD CONSTRAINT bookings_charge_key_key UNIQUE (charge_key),
    ADD CONSTRAINT bookings_fingerprint_shape CHECK (checkout_fingerprint ~ '^[0-9a-f]{64}$');

-- For the job that finishes interrupted payments. Almost always empty.
CREATE INDEX bookings_pending ON bookings (booked_at) WHERE status = 'PENDING';

-- One row per confirmed booking that cost something. A declined charge leaves no trace here.
CREATE TABLE payments (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    booking_id   bigint      NOT NULL,
    amount_cents bigint      NOT NULL,
    currency     text        NOT NULL,
    paid_at      timestamptz NOT NULL,
    CONSTRAINT payments_booking_fkey FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT payments_booking_key UNIQUE (booking_id),
    CONSTRAINT payments_amount_positive CHECK (amount_cents > 0),
    CONSTRAINT payments_currency_supported CHECK (currency = 'USD')
);

-- What the mock payment provider remembers, as a real one would in its own system. Only MockPaymentProvider uses it, so
-- nothing refers to it, and it goes away with the mock.
CREATE TABLE mock_provider_charges (
    charge_key   uuid   NOT NULL,
    -- CLOSED: never charged, and it can't be any more.
    status       text   NOT NULL,
    amount_cents bigint,
    currency     text   NOT NULL,
    CONSTRAINT mock_provider_charges_pkey PRIMARY KEY (charge_key),
    CONSTRAINT mock_provider_charges_status_known CHECK (status IN ('CHARGED', 'CLOSED')),
    CONSTRAINT mock_provider_charges_amount_if_charged CHECK ((status = 'CHARGED') = (amount_cents IS NOT NULL)),
    CONSTRAINT mock_provider_charges_currency_supported CHECK (currency = 'USD')
);
