CREATE TABLE audit_event
(
    id            UUID PRIMARY KEY,
    workspace_id  UUID         NOT NULL REFERENCES workspace (id) ON DELETE CASCADE,
    actor_id      UUID         REFERENCES users (id) ON DELETE SET NULL,
    actor_name    VARCHAR(100),
    action        VARCHAR(40)  NOT NULL,
    resource_type VARCHAR(20)  NOT NULL,
    resource_id   UUID,
    resource_name VARCHAR(200),
    details       TEXT,
    created_at    TIMESTAMPTZ  NOT NULL
);

CREATE INDEX ix_audit_workspace_time ON audit_event (workspace_id, created_at DESC, id DESC);
CREATE INDEX ix_audit_resource_time ON audit_event (resource_id, created_at DESC, id DESC);
