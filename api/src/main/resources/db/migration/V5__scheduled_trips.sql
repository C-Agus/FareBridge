-- NET-04: scheduled trips. Each is one run of a vehicle along a route, on certain days of the week, with
-- one time at every position on the route.

-- A trip belongs to the day it starts. One column per day, so that no row can hold an unknown or repeated day.
CREATE TABLE scheduled_trips (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    route_id       bigint  NOT NULL,
    runs_monday    boolean NOT NULL,
    runs_tuesday   boolean NOT NULL,
    runs_wednesday boolean NOT NULL,
    runs_thursday  boolean NOT NULL,
    runs_friday    boolean NOT NULL,
    runs_saturday  boolean NOT NULL,
    runs_sunday    boolean NOT NULL,
    CONSTRAINT scheduled_trips_route_fkey FOREIGN KEY (route_id) REFERENCES routes (id),
    CONSTRAINT scheduled_trips_some_running_day CHECK (
        runs_monday OR runs_tuesday OR runs_wednesday OR runs_thursday OR runs_friday OR runs_saturday
        OR runs_sunday),
    -- The id is already unique. This lets stop_times reference a trip together with its route, and its
    -- index finds a route's trips.
    CONSTRAINT scheduled_trips_route_and_id_key UNIQUE (route_id, id)
);

-- Times are whole minutes after midnight of the day the trip starts, in the town's local time. They pass
-- 1440 when the trip runs past midnight: 00:10 the next day is 1450. At the last stop it is the arrival time.
CREATE TABLE stop_times (
    trip_id           bigint  NOT NULL,
    route_id          bigint  NOT NULL,
    position          integer NOT NULL,
    minutes           integer NOT NULL,
    -- The previous position and its time, so that a CHECK, which sees only one row, can compare the two.
    -- The foreign key below keeps the copy equal to the original. Both are NULL at position 1.
    previous_position integer GENERATED ALWAYS AS (NULLIF(position - 1, 0)) STORED,
    previous_minutes  integer,
    CONSTRAINT stop_times_pkey PRIMARY KEY (trip_id, position),
    -- These two share route_id, so a trip can only have times for positions on its own route.
    CONSTRAINT stop_times_trip_fkey FOREIGN KEY (route_id, trip_id) REFERENCES scheduled_trips (route_id, id),
    CONSTRAINT stop_times_route_position_fkey FOREIGN KEY (route_id, position)
        REFERENCES route_stops (route_id, position),
    -- The next four make times strictly increase from position 1, with no position skipped. Only positions
    -- missing from the end of the route are left for Java to catch.
    CONSTRAINT stop_times_time_key UNIQUE (trip_id, position, minutes),
    CONSTRAINT stop_times_previous_fkey FOREIGN KEY (trip_id, previous_position, previous_minutes)
        REFERENCES stop_times (trip_id, position, minutes),
    -- Without this, a NULL previous_minutes would switch the foreign key off.
    CONSTRAINT stop_times_previous_unless_first CHECK ((position = 1) = (previous_minutes IS NULL)),
    CONSTRAINT stop_times_strictly_increasing CHECK (minutes > previous_minutes),
    CONSTRAINT stop_times_starts_on_its_day CHECK (position > 1 OR minutes BETWEEN 0 AND 1439)
);
