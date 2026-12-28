-- BKG-02 and BKG-04: how a booking was paid for. No endpoint could make bookings before this, so there are none to fill in.
ALTER TABLE bookings
    -- What the rider shows when boarding. Random, so that it doesn't tell how many bookings there are.
    ADD COLUMN reference text NOT NULL,
    ADD COLUMN status text NOT NULL,
    -- Chosen by the client when checkout opens, and the same in every attempt to pay for it.
    ADD COLUMN checkout_id uuid NOT NULL,
    -- SHA-256 of what the rider saw and agreed to. A repeat with another one isn't a repeat.
    ADD COLUMN checkout_fingerprint text NOT NULL,
    ADD CONSTRAINT bookings_reference_key UNIQUE (reference),
    -- No characters that look alike: 0 and O, 1, I and L, U and V.
    ADD CONSTRAINT bookings_reference_shape CHECK (reference ~ '^[2-9A-HJKMNP-TV-Z]{8}$'),
    ADD CONSTRAINT bookings_status_known CHECK (status IN ('CONFIRMED')),
    -- One booking per checkout, whatever the API does. Its index also finds a rider's bookings.
    ADD CONSTRAINT bookings_checkout_key UNIQUE (rider_id, checkout_id),
    ADD CONSTRAINT bookings_fingerprint_shape CHECK (checkout_fingerprint ~ '^[0-9a-f]{64}$');

-- One row per charge that the payment provider approved. A declined one leaves no trace, and a free trip has no payment.
CREATE TABLE payments (
    id           bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    booking_id   bigint      NOT NULL,
    amount_cents bigint      NOT NULL,
    currency     text        NOT NULL,
    -- Our name for the charge, which finds it at the provider. Never anything about the card.
    charge_key   text        NOT NULL,
    paid_at      timestamptz NOT NULL,
    CONSTRAINT payments_booking_fkey FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT payments_booking_key UNIQUE (booking_id),
    CONSTRAINT payments_charge_key_key UNIQUE (charge_key),
    CONSTRAINT payments_amount_positive CHECK (amount_cents > 0),
    CONSTRAINT payments_currency_supported CHECK (currency = 'USD')
);
