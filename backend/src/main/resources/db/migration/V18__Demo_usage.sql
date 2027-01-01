CREATE TABLE demo_usage
(
    id         UUID PRIMARY KEY,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_demo_usage_user_time ON demo_usage (user_id, created_at);
CREATE INDEX ix_app_service_standalone_created ON app_service (created_at) WHERE application_id IS NULL;
