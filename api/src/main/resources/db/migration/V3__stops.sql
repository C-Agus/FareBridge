-- NET-02: stops. A stop doesn't belong to an operator: the operators that serve it are found through
-- their routes (NET-03), so two operators can share one.
CREATE TABLE stops (
    id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name      text NOT NULL,
    -- Not numeric(p, s): that rounds before the range is checked, so 90.0000001 would be accepted as 90.
    latitude  double precision NOT NULL,
    longitude double precision NOT NULL,
    CONSTRAINT stops_name_not_blank CHECK (btrim(name, E' \t\r\n') <> ''),
    CONSTRAINT stops_latitude_range CHECK (latitude BETWEEN -90 AND 90),
    CONSTRAINT stops_longitude_range CHECK (longitude BETWEEN -180 AND 180)
);
