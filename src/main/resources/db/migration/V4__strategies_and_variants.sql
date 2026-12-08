CREATE TABLE feature_strategies (
    id            UUID          PRIMARY KEY,
    feature_name  VARCHAR(100)  NOT NULL REFERENCES features (name) ON DELETE CASCADE,
    environment   VARCHAR(100)  NOT NULL REFERENCES environments (name) ON DELETE CASCADE,
    name          VARCHAR(100)  NOT NULL,
    title         VARCHAR(200),
    parameters    JSONB         NOT NULL DEFAULT '{}',
    constraints   JSONB         NOT NULL DEFAULT '[]',
    variants      JSONB         NOT NULL DEFAULT '[]',
    sort_order    INT           NOT NULL DEFAULT 0,
    disabled      BOOLEAN       NOT NULL DEFAULT FALSE
);

CREATE INDEX feature_strategies_feature_idx ON feature_strategies (feature_name, environment);

ALTER TABLE feature_environments ADD COLUMN variants JSONB NOT NULL DEFAULT '[]';
