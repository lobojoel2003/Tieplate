-- Tieplate schema. Records are append-only: inspection data is never updated
-- or deleted, and every stored record is linked into a SHA-256 hash chain.

CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE railroad (
    id               uuid PRIMARY KEY,
    name             text NOT NULL,
    reporting_mark   text NOT NULL,
    timezone         text NOT NULL,
    records_location text NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE app_user (
    id            uuid PRIMARY KEY,
    railroad_id   uuid NOT NULL REFERENCES railroad (id),
    username      text NOT NULL UNIQUE,
    display_name  text NOT NULL,
    role          text NOT NULL CHECK (role IN ('INSPECTOR', 'ROADMASTER', 'ADMIN')),
    qualification text,
    password_hash text NOT NULL,
    active        boolean NOT NULL DEFAULT true,
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE api_token (
    token_hash text PRIMARY KEY,
    user_id    uuid NOT NULL REFERENCES app_user (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz
);
CREATE INDEX api_token_user ON api_token (user_id);

-- One signing key per user per device. A key can be revoked but never deleted
-- or moved to another user, so every signature ever made stays verifiable
-- and attributable to exactly one person (49 CFR 213.241(j)(3)).
CREATE TABLE author_key (
    key_id        text PRIMARY KEY,
    user_id       uuid NOT NULL REFERENCES app_user (id),
    device_id     text NOT NULL,
    public_key    bytea NOT NULL UNIQUE CHECK (length(public_key) = 32),
    registered_at timestamptz NOT NULL DEFAULT now(),
    revoked_at    timestamptz
);

CREATE TABLE line (
    id          text PRIMARY KEY,
    railroad_id uuid NOT NULL REFERENCES railroad (id),
    name        text NOT NULL,
    geom        geometry(LineString, 4326) NOT NULL
);
CREATE INDEX line_geom ON line USING gist (geom);
CREATE INDEX line_geog ON line USING gist ((geom::geography));

CREATE TABLE line_calibration (
    line_id    text NOT NULL REFERENCES line (id) ON DELETE CASCADE,
    distance_m double precision NOT NULL,
    milepost   bigint NOT NULL,
    PRIMARY KEY (line_id, distance_m)
);

CREATE TABLE track_segment (
    id                    text PRIMARY KEY,
    railroad_id           uuid NOT NULL REFERENCES railroad (id),
    line_id               text NOT NULL REFERENCES line (id),
    name                  text NOT NULL,
    track_name            text NOT NULL,
    track_type            text NOT NULL,
    track_class           text NOT NULL,
    from_mp               bigint NOT NULL,
    to_mp                 bigint NOT NULL,
    passenger_or_heavy    boolean NOT NULL DEFAULT false,
    used_less_than_weekly boolean NOT NULL DEFAULT false,
    turnouts              integer NOT NULL DEFAULT 0,
    sort_order            integer NOT NULL DEFAULT 0,
    CHECK (to_mp > from_mp)
);

-- ---------------------------------------------------------------------------
-- The ledger: every signed record, in arrival order, hash-chained per railroad.
-- ---------------------------------------------------------------------------
CREATE TABLE ledger (
    seq             bigint NOT NULL,
    railroad_id     uuid NOT NULL REFERENCES railroad (id),
    record_id       uuid NOT NULL UNIQUE,
    kind            text NOT NULL CHECK (kind IN ('INSPECTION', 'AMENDMENT', 'REMEDIATION')),
    author_id       uuid NOT NULL REFERENCES app_user (id),
    key_id          text NOT NULL REFERENCES author_key (key_id),
    device_id       text NOT NULL,
    device_seq      bigint NOT NULL,
    record_hash     char(64) NOT NULL,
    envelope        jsonb NOT NULL,
    canonical       text NOT NULL,
    signed_at       timestamptz NOT NULL,
    received_at     timestamptz NOT NULL,
    prev_entry_hash char(64) NOT NULL,
    entry_hash      char(64) NOT NULL UNIQUE,
    PRIMARY KEY (railroad_id, seq),
    UNIQUE (device_id, device_seq)
);

-- Read models derived from the ledger, written in the same transaction.
CREATE TABLE inspection (
    record_id       uuid PRIMARY KEY REFERENCES ledger (record_id),
    railroad_id     uuid NOT NULL REFERENCES railroad (id),
    line_id         text NOT NULL,
    track_name      text NOT NULL,
    track_type      text NOT NULL,
    track_class     text NOT NULL,
    inspection_type text NOT NULL,
    method          text NOT NULL,
    inspection_date date NOT NULL,
    from_mp         bigint NOT NULL,
    to_mp           bigint NOT NULL,
    segment_ids     text[] NOT NULL,
    inspector_id    uuid NOT NULL REFERENCES app_user (id),
    inspector_name  text NOT NULL,
    completed_at    timestamptz NOT NULL,
    signed_at       timestamptz NOT NULL,
    received_at     timestamptz NOT NULL,
    deviation_count integer NOT NULL
);
CREATE INDEX inspection_date ON inspection (railroad_id, inspection_date);
CREATE INDEX inspection_segments ON inspection USING gin (segment_ids);

CREATE TABLE deviation (
    id                uuid PRIMARY KEY,
    record_id         uuid NOT NULL REFERENCES inspection (record_id),
    code              text NOT NULL,
    title             text NOT NULL,
    cfr               text NOT NULL,
    line_id           text NOT NULL,
    milepost          bigint NOT NULL,
    geom              geometry(Point, 4326),
    remedial_type     text NOT NULL,
    remedy            text NOT NULL,
    freight_mph       integer,
    passenger_mph     integer,
    limits_from_mp    bigint,
    limits_to_mp      bigint,
    leaves_open       boolean NOT NULL
);
CREATE INDEX deviation_record ON deviation (record_id);
CREATE INDEX deviation_geom ON deviation USING gist (geom);

CREATE TABLE amendment (
    record_id        uuid PRIMARY KEY REFERENCES ledger (record_id),
    amends_record_id uuid NOT NULL REFERENCES ledger (record_id),
    author_id        uuid NOT NULL REFERENCES app_user (id),
    reason           text NOT NULL,
    amended_at       timestamptz NOT NULL
);
CREATE INDEX amendment_target ON amendment (amends_record_id);

CREATE TABLE remediation (
    record_id            uuid PRIMARY KEY REFERENCES ledger (record_id),
    deviation_id         uuid NOT NULL UNIQUE REFERENCES deviation (id),
    inspection_record_id uuid NOT NULL REFERENCES inspection (record_id),
    repaired_on          date NOT NULL,
    author_id            uuid NOT NULL REFERENCES app_user (id)
);

CREATE TABLE photo (
    sha256      char(64) PRIMARY KEY,
    mime_type   text NOT NULL,
    bytes       bytea NOT NULL,
    uploaded_by uuid NOT NULL REFERENCES app_user (id),
    received_at timestamptz NOT NULL DEFAULT now()
);

CREATE VIEW open_deviation AS
SELECT d.*
FROM deviation d
WHERE d.leaves_open
  AND NOT EXISTS (SELECT 1 FROM remediation r WHERE r.deviation_id = d.id);

-- ---------------------------------------------------------------------------
-- Append-only enforcement. Completed records cannot be modified or replaced
-- (213.241(j)(4)); amendments are separate rows (213.241(j)(6)).
-- ---------------------------------------------------------------------------
CREATE FUNCTION tp_forbid_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'Tieplate records are append-only: % on % is not allowed', TG_OP, TG_TABLE_NAME
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

DO
$$
    DECLARE
        t text;
    BEGIN
        FOREACH t IN ARRAY ARRAY ['ledger', 'inspection', 'deviation', 'amendment', 'remediation', 'photo']
            LOOP
                EXECUTE format('CREATE TRIGGER %I BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION tp_forbid_change()',
                               t || '_append_only', t);
                EXECUTE format('CREATE TRIGGER %I BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION tp_forbid_change()',
                               t || '_no_truncate', t);
            END LOOP;
    END;
$$;

-- Keys may only be revoked: no other column of author_key may change, and rows may not be deleted.
CREATE FUNCTION tp_key_revoke_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Signing keys cannot be deleted' USING ERRCODE = 'insufficient_privilege';
    END IF;
    IF NEW.key_id <> OLD.key_id OR NEW.user_id <> OLD.user_id OR NEW.public_key <> OLD.public_key
        OR NEW.device_id <> OLD.device_id OR NEW.registered_at <> OLD.registered_at
        OR (OLD.revoked_at IS NOT NULL AND NEW.revoked_at IS DISTINCT FROM OLD.revoked_at) THEN
        RAISE EXCEPTION 'Signing keys can only be revoked' USING ERRCODE = 'insufficient_privilege';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER author_key_revoke_only
    BEFORE UPDATE OR DELETE
    ON author_key
    FOR EACH ROW
EXECUTE FUNCTION tp_key_revoke_only();
