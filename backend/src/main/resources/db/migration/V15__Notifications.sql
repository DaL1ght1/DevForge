CREATE TABLE notification
(
    id           UUID PRIMARY KEY,
    user_id      UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    workspace_id UUID         REFERENCES workspace (id) ON DELETE CASCADE,
    type         VARCHAR(40)  NOT NULL,
    title        VARCHAR(200) NOT NULL,
    body         VARCHAR(500),
    link         VARCHAR(300),
    read_at      TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL
);

CREATE INDEX ix_notification_user_time ON notification (user_id, created_at DESC, id DESC);
CREATE INDEX ix_notification_unread ON notification (user_id) WHERE read_at IS NULL;

CREATE TABLE workspace_notification_settings
(
    workspace_id      UUID PRIMARY KEY REFERENCES workspace (id) ON DELETE CASCADE,
    slack_webhook_enc TEXT,
    events            VARCHAR(200) NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL
);
