DROP TABLE tasks;

CREATE TABLE environments (
    name        VARCHAR(100) PRIMARY KEY,
    type        VARCHAR(50)  NOT NULL,
    sort_order  INT          NOT NULL DEFAULT 0
);

INSERT INTO environments (name, type, sort_order) VALUES
    ('development', 'development', 1),
    ('production', 'production', 2);

CREATE TABLE features (
    name            VARCHAR(100)  PRIMARY KEY,
    project         VARCHAR(100)  NOT NULL DEFAULT 'default',
    description     VARCHAR(1000),
    type            VARCHAR(50)   NOT NULL DEFAULT 'release',
    stale           BOOLEAN       NOT NULL DEFAULT FALSE,
    impression_data BOOLEAN       NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE feature_environments (
    feature_name  VARCHAR(100) NOT NULL REFERENCES features (name) ON DELETE CASCADE,
    environment   VARCHAR(100) NOT NULL REFERENCES environments (name) ON DELETE CASCADE,
    enabled       BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (feature_name, environment)
);

CREATE TABLE api_tokens (
    id           BIGSERIAL     PRIMARY KEY,
    name         VARCHAR(100)  NOT NULL,
    type         VARCHAR(20)   NOT NULL,
    environment  VARCHAR(100)  NOT NULL REFERENCES environments (name) ON DELETE CASCADE,
    secret       VARCHAR(200)  NOT NULL UNIQUE,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
