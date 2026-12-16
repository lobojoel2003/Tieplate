-- Linear referencing in PostGIS. Distances use the sphere (use_spheroid = false),
-- the same model as the Kotlin LinearReferencer in the core module, so the
-- server and the Android app compute identical mileposts.

-- Milepost (thousandths) at p_dist meters along a line, interpolated between calibration points.
CREATE FUNCTION tp_mp_at(p_line text, p_dist double precision) RETURNS bigint
    LANGUAGE plpgsql STABLE AS
$$
DECLARE
    a line_calibration;
    b line_calibration;
    n integer;
BEGIN
    SELECT count(*) INTO n FROM line_calibration WHERE line_id = p_line;
    IF n = 0 THEN
        RAISE EXCEPTION 'line % has no milepost calibration', p_line;
    END IF;
    IF n = 1 THEN
        SELECT * INTO a FROM line_calibration WHERE line_id = p_line;
        RETURN a.milepost + round((p_dist - a.distance_m) / 1609.344 * 1000);
    END IF;
    SELECT * INTO b FROM line_calibration WHERE line_id = p_line AND distance_m >= p_dist ORDER BY distance_m LIMIT 1;
    IF NOT FOUND THEN
        SELECT * INTO b FROM line_calibration WHERE line_id = p_line ORDER BY distance_m DESC LIMIT 1;
    END IF;
    SELECT * INTO a FROM line_calibration WHERE line_id = p_line AND distance_m < b.distance_m ORDER BY distance_m DESC LIMIT 1;
    IF NOT FOUND THEN
        a := b;
        SELECT * INTO b FROM line_calibration WHERE line_id = p_line AND distance_m > a.distance_m ORDER BY distance_m LIMIT 1;
    END IF;
    RETURN round(a.milepost + (p_dist - a.distance_m) / (b.distance_m - a.distance_m) * (b.milepost - a.milepost));
END;
$$;

-- Meters along a line of milepost p_mp (thousandths).
CREATE FUNCTION tp_distance_at(p_line text, p_mp bigint) RETURNS double precision
    LANGUAGE plpgsql STABLE AS
$$
DECLARE
    a line_calibration;
    b line_calibration;
    n integer;
BEGIN
    SELECT count(*) INTO n FROM line_calibration WHERE line_id = p_line;
    IF n = 0 THEN
        RAISE EXCEPTION 'line % has no milepost calibration', p_line;
    END IF;
    IF n = 1 THEN
        SELECT * INTO a FROM line_calibration WHERE line_id = p_line;
        RETURN a.distance_m + (p_mp - a.milepost) / 1000.0 * 1609.344;
    END IF;
    SELECT * INTO b FROM line_calibration WHERE line_id = p_line AND milepost >= p_mp ORDER BY milepost LIMIT 1;
    IF NOT FOUND THEN
        SELECT * INTO b FROM line_calibration WHERE line_id = p_line ORDER BY milepost DESC LIMIT 1;
    END IF;
    SELECT * INTO a FROM line_calibration WHERE line_id = p_line AND milepost < b.milepost ORDER BY milepost DESC LIMIT 1;
    IF NOT FOUND THEN
        a := b;
        SELECT * INTO b FROM line_calibration WHERE line_id = p_line AND milepost > a.milepost ORDER BY milepost LIMIT 1;
    END IF;
    RETURN a.distance_m + (p_mp - a.milepost)::double precision / (b.milepost - a.milepost) * (b.distance_m - a.distance_m);
END;
$$;

CREATE FUNCTION tp_line_length(p_line text) RETURNS double precision
    LANGUAGE sql STABLE AS
$$
SELECT ST_Length(geom::geography, false) FROM line WHERE id = p_line
$$;

-- Fraction (0..1) along a line of milepost p_mp, clamped to the line.
CREATE FUNCTION tp_fraction_at(p_line text, p_mp bigint) RETURNS double precision
    LANGUAGE sql STABLE AS
$$
SELECT greatest(0.0, least(1.0, tp_distance_at(p_line, p_mp) / tp_line_length(p_line)))
$$;

-- The point on a line at milepost p_mp.
CREATE FUNCTION tp_point_at(p_line text, p_mp bigint) RETURNS geometry
    LANGUAGE sql STABLE AS
$$
SELECT ST_LineInterpolatePoint(geom::geography, tp_fraction_at(p_line, p_mp), false)::geometry
FROM line
WHERE id = p_line
$$;

-- The centerline between two mileposts. The end points come from the sphere (tp_point_at);
-- they lie on the line, so locating them on the planar geometry is exact. (ST_LineSubstring on
-- geography returns skewed results in PostGIS 3.5, so it is not used.)
CREATE FUNCTION tp_slice(p_line text, p_from bigint, p_to bigint) RETURNS geometry
    LANGUAGE sql STABLE AS
$$
WITH f AS (SELECT l.geom,
                  ST_LineLocatePoint(l.geom, tp_point_at(p_line, least(p_from, p_to)))    AS a,
                  ST_LineLocatePoint(l.geom, tp_point_at(p_line, greatest(p_from, p_to))) AS b
           FROM line l
           WHERE l.id = p_line)
SELECT ST_LineSubstring(geom, least(a, b), greatest(a, b))
FROM f
$$;

-- Projects a WGS 84 position onto the nearest line of a railroad within p_max_offset meters.
-- Like the Kotlin LinearReferencer, each segment is projected in a local plane with longitude
-- scaled by cos(latitude), and the along-line distance is summed on the sphere.
CREATE FUNCTION tp_locate(p_railroad uuid, p_lon double precision, p_lat double precision, p_max_offset double precision DEFAULT 75)
    RETURNS TABLE
            (
                line_id    text,
                milepost   bigint,
                distance_m double precision,
                offset_m   double precision
            )
    LANGUAGE sql STABLE AS
$$
WITH p AS (SELECT ST_SetSRID(ST_MakePoint(p_lon, p_lat), 4326) AS pt),
     cand AS (SELECT l.id, l.geom
              FROM line l,
                   p
              WHERE l.railroad_id = p_railroad
                AND ST_DWithin(l.geom::geography, p.pt::geography, p_max_offset, false)),
     seg AS (SELECT c.id,
                    d.geom                                                       AS g,
                    ST_Length(d.geom::geography, false)                          AS len,
                    coalesce(sum(ST_Length(d.geom::geography, false))
                             OVER (PARTITION BY c.id ORDER BY d.path[1]
                                 ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0) AS before,
                    cos(radians((ST_Y(ST_StartPoint(d.geom)) + ST_Y(ST_EndPoint(d.geom))) / 2)) AS k
             FROM cand c,
                  ST_DumpSegments(c.geom) d),
     best AS (SELECT s.id,
                     s.before + ST_LineLocatePoint(ST_Scale(s.g, s.k, 1), ST_Scale(p.pt, s.k, 1)) * s.len AS along,
                     ST_Distance(s.g::geography, p.pt::geography, false)                                AS off
              FROM seg s,
                   p
              ORDER BY off
              LIMIT 1)
SELECT id, tp_mp_at(id, along), along, off
FROM best
$$;
