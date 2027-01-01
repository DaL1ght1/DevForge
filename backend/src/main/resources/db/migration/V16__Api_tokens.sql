CREATE TABLE api_token
(
    id           UUID PRIMARY KEY,
    user_id      UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    workspace_id UUID         NOT NULL REFERENCES workspace (id) ON DELETE CASCADE,
    name         VARCHAR(80)  NOT NULL,
    token_prefix VARCHAR(16)  NOT NULL,
    token_hash   CHAR(64)     NOT NULL,
    scopes       VARCHAR(200) NOT NULL,
    expires_at   TIMESTAMPTZ,
    last_used_at TIMESTAMPTZ,
    revoked_at   TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_api_token_hash UNIQUE (token_hash)
);

CREATE INDEX ix_api_token_user ON api_token (user_id, created_at DESC);
