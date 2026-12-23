-- NET-03: each route has one operator, one of that operator's modes, and an ordered list of stops.

-- Lets the exclusion constraint below compare plain numbers with "=". Ships with PostgreSQL.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE routes (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    operator_id bigint NOT NULL,
    mode        text   NOT NULL,
    -- Both columns together, so the mode must be one the operator runs. This also guarantees that the
    -- operator exists.
    CONSTRAINT routes_operator_mode_fkey FOREIGN KEY (operator_id, mode)
        REFERENCES operator_modes (operator_id, mode)
);

-- A place on a route is identified by its position, not its stop, because a loop visits a stop more than
-- once. Java checks that a route has at least two stops, and numbers the positions without gaps.
CREATE TABLE route_stops (
    route_id bigint  NOT NULL,
    position integer NOT NULL,
    stop_id  bigint  NOT NULL,
    CONSTRAINT route_stops_pkey PRIMARY KEY (route_id, position),
    CONSTRAINT route_stops_route_fkey FOREIGN KEY (route_id) REFERENCES routes (id),
    CONSTRAINT route_stops_stop_fkey FOREIGN KEY (stop_id) REFERENCES stops (id),
    CONSTRAINT route_stops_position_from_one CHECK (position >= 1),
    -- Never the same stop twice in a row. Each row covers its own position and the next one, so two rows
    -- with the same route and stop overlap (&&) when their positions are neighbours. (Equal positions already break the primary key.)
    CONSTRAINT route_stops_no_immediate_repeat EXCLUDE USING gist (
        route_id WITH =,
        stop_id WITH =,
        int4range(position, position + 1, '[]') WITH &&
    )
);
