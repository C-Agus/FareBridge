-- NET-02: each stop has its own time zone, which replaces one setting for the whole town (D21, D22).
ALTER TABLE stops
    -- The default only fills in the stops that already exist: until now every one was in the town's zone, and
    -- this was its default. It is dropped below, so a new stop has to say its own.
    ADD COLUMN time_zone text NOT NULL DEFAULT 'America/New_York',
    -- A name of a place, because an offset such as UTC-5, EST or Etc/GMT+5 ignores daylight saving time.
    -- No digits: PostgreSQL would read a name such as America/Foo5 as an offset of five hours.
    ADD CONSTRAINT stops_time_zone_is_a_place CHECK (
        time_zone ~ '^(Africa|America|Antarctica|Arctic|Asia|Atlantic|Australia|Europe|Indian|Pacific)(/[A-Za-z_-]+){1,2}$'),
    -- Never false: PostgreSQL stops with an error of its own if it doesn't know the zone. A CHECK can't look
    -- in pg_timezone_names, because it can't contain a query.
    ADD CONSTRAINT stops_time_zone_known CHECK (
        (TIMESTAMPTZ '2000-01-01 00:00:00+00' AT TIME ZONE time_zone) IS NOT NULL);

ALTER TABLE stops ALTER COLUMN time_zone DROP DEFAULT;

-- NET-04: V5 says "the town's local time". The columns stay the same, but not what they mean.
COMMENT ON TABLE scheduled_trips IS
    'The running days are those on which the trip starts, in the time zone of the first stop of its route.';
COMMENT ON COLUMN stop_times.minutes IS
    'At position 1, minutes after midnight in the time zone of the first stop of the route: 545 is 9:05. After that, the same number plus the real minutes since the start, whatever the clocks do.';
