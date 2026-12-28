-- SET-01: the platform's share of each leg's fare, with the date it takes effect. No end date: a rate applies until the
-- next one, as fares do.
CREATE TABLE commission_rates (
    -- The first day on which the rate applies, in the platform's time zone (PLATFORM_TIME_ZONE).
    effective_from    date    NOT NULL,
    -- Hundredths of a percent, so 1000 is 10%. A whole number, so that no fee is calculated with fractions.
    rate_basis_points integer NOT NULL,
    CONSTRAINT commission_rates_pkey PRIMARY KEY (effective_from),
    CONSTRAINT commission_rates_rate_range CHECK (rate_basis_points BETWEEN 0 AND 10000)
);

-- The initial rate, from before the first booking could be made. Not demo data: every platform needs a rate.
INSERT INTO commission_rates (effective_from, rate_basis_points) VALUES ('2026-01-01', 1000);
