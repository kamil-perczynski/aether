-- #10: archived toggles keep their name reserved and can be restored
ALTER TABLE features ADD COLUMN archived_at TIMESTAMPTZ;

-- #9: append-only record of every change
CREATE TABLE audit_events (
    id           BIGSERIAL     PRIMARY KEY,
    occurred_at  TIMESTAMPTZ   NOT NULL,
    actor_id     VARCHAR(200)  NOT NULL,
    actor_name   VARCHAR(200)  NOT NULL,
    action       VARCHAR(50)   NOT NULL,
    target_type  VARCHAR(30)   NOT NULL,
    target_name  VARCHAR(200)  NOT NULL,
    environment  VARCHAR(100),
    before       JSONB,
    after        JSONB
);

CREATE INDEX audit_events_occurred_idx ON audit_events (occurred_at DESC);
CREATE INDEX audit_events_target_idx ON audit_events (target_type, target_name, occurred_at DESC);

-- #12: SDK instances seen per environment
CREATE TABLE client_instances (
    app_name     VARCHAR(200)  NOT NULL,
    instance_id  VARCHAR(200)  NOT NULL,
    environment  VARCHAR(100)  NOT NULL REFERENCES environments (name) ON DELETE CASCADE,
    sdk_version  VARCHAR(100),
    first_seen   TIMESTAMPTZ   NOT NULL,
    last_seen    TIMESTAMPTZ   NOT NULL,
    PRIMARY KEY (app_name, instance_id, environment)
);

-- #12: evaluation counts in hourly buckets
CREATE TABLE feature_metrics (
    feature_name  VARCHAR(100)  NOT NULL REFERENCES features (name) ON DELETE CASCADE,
    environment   VARCHAR(100)  NOT NULL REFERENCES environments (name) ON DELETE CASCADE,
    app_name      VARCHAR(200)  NOT NULL,
    hour          TIMESTAMPTZ   NOT NULL,
    yes           BIGINT        NOT NULL,
    no            BIGINT        NOT NULL,
    last_seen     TIMESTAMPTZ   NOT NULL,
    PRIMARY KEY (feature_name, environment, app_name, hour)
);

CREATE TABLE feature_variant_metrics (
    feature_name  VARCHAR(100)  NOT NULL REFERENCES features (name) ON DELETE CASCADE,
    environment   VARCHAR(100)  NOT NULL REFERENCES environments (name) ON DELETE CASCADE,
    app_name      VARCHAR(200)  NOT NULL,
    hour          TIMESTAMPTZ   NOT NULL,
    variant       VARCHAR(100)  NOT NULL,
    count         BIGINT        NOT NULL,
    PRIMARY KEY (feature_name, environment, app_name, hour, variant)
);

CREATE INDEX feature_metrics_hour_idx ON feature_metrics (hour);
CREATE INDEX feature_variant_metrics_hour_idx ON feature_variant_metrics (hour);
