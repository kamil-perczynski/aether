ALTER TABLE features ADD COLUMN last_modified_at TIMESTAMPTZ;

UPDATE features f
SET last_modified_at = GREATEST(
    f.created_at,
    COALESCE((SELECT max(fe.updated_at) FROM feature_environments fe WHERE fe.feature_name = f.name), f.created_at)
);

ALTER TABLE features ALTER COLUMN last_modified_at SET NOT NULL;

-- The toggle's last_modified_at is now the single source of truth for changes
ALTER TABLE feature_environments DROP COLUMN updated_at;
