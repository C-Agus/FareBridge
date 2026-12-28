-- BKG-03: what was sold. Fares, times and the commission rate are copies, so that a later change to them doesn't change
-- a booking. There is no total here: it is the sum of the legs' fares, so the two can't disagree.
CREATE TABLE bookings (
    id                      bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    rider_id                bigint      NOT NULL,
    booked_at               timestamptz NOT NULL,
    -- The rate in force at booked_at (SET-01), in hundredths of a percent.
    commission_basis_points integer     NOT NULL,
    CONSTRAINT bookings_rider_fkey FOREIGN KEY (rider_id) REFERENCES users (id),
    CONSTRAINT bookings_commission_range CHECK (commission_basis_points BETWEEN 0 AND 10000)
);

-- One row per ride, in travel order. That a booking has at least one is checked in Java.
CREATE TABLE booking_legs (
    booking_id          bigint      NOT NULL,
    position            integer     NOT NULL,
    operator_id         bigint      NOT NULL,
    trip_id             bigint      NOT NULL,
    -- The day on which the trip starts, in the time zone of its first stop. A rider can board on another day.
    trip_start_date     date        NOT NULL,
    from_stop_id        bigint      NOT NULL,
    to_stop_id          bigint      NOT NULL,
    -- Each time in three parts: the exact moment, and the clock and time zone of the stop then. The clock alone is
    -- ambiguous on the night when clocks go back. It isn't calculated from the other two, because the rules of a time
    -- zone can change, and the rider keeps what the ticket says. The travel date is the date of departure_local.
    departs_at          timestamptz NOT NULL,
    departure_local     timestamp   NOT NULL,
    departure_time_zone text        NOT NULL,
    arrives_at          timestamptz NOT NULL,
    arrival_local       timestamp   NOT NULL,
    arrival_time_zone   text        NOT NULL,
    fare_cents          bigint      NOT NULL,
    currency            text        NOT NULL,
    CONSTRAINT booking_legs_pkey PRIMARY KEY (booking_id, position),
    CONSTRAINT booking_legs_booking_fkey FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT booking_legs_operator_fkey FOREIGN KEY (operator_id) REFERENCES operators (id),
    CONSTRAINT booking_legs_trip_fkey FOREIGN KEY (trip_id) REFERENCES scheduled_trips (id),
    CONSTRAINT booking_legs_from_stop_fkey FOREIGN KEY (from_stop_id) REFERENCES stops (id),
    CONSTRAINT booking_legs_to_stop_fkey FOREIGN KEY (to_stop_id) REFERENCES stops (id),
    CONSTRAINT booking_legs_position_from_one CHECK (position >= 1),
    CONSTRAINT booking_legs_arrives_after_departure CHECK (arrives_at > departs_at),
    -- No place on earth is further from UTC than this. Comparing with PostgreSQL's own time zone data would be stricter,
    -- but a backup couldn't be restored if that data has changed since.
    CONSTRAINT booking_legs_departure_agrees CHECK (
        departure_local - (departs_at AT TIME ZONE 'UTC') BETWEEN INTERVAL '-12 hours' AND INTERVAL '14 hours'),
    CONSTRAINT booking_legs_arrival_agrees CHECK (
        arrival_local - (arrives_at AT TIME ZONE 'UTC') BETWEEN INTERVAL '-12 hours' AND INTERVAL '14 hours'),
    CONSTRAINT booking_legs_fare_not_negative CHECK (fare_cents >= 0),
    CONSTRAINT booking_legs_currency_supported CHECK (currency = 'USD')
);
