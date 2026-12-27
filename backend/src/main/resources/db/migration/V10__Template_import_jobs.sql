CREATE TABLE template_import_job
(
    id                  UUID PRIMARY KEY,
    workspace_id        UUID         NOT NULL REFERENCES workspace (id) ON DELETE CASCADE,
    requested_by        UUID         REFERENCES users (id) ON DELETE SET NULL,
    installation_id     BIGINT       NOT NULL,
    repository          VARCHAR(200) NOT NULL,
    ref                 VARCHAR(250),
    path                VARCHAR(300),
    status              VARCHAR(10)  NOT NULL,
    commit_sha          VARCHAR(64),
    template_version_id UUID         REFERENCES template_versions (id) ON DELETE SET NULL,
    unchanged           BOOLEAN      NOT NULL DEFAULT FALSE,
    message             VARCHAR(1000),
    issues              TEXT,
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_template_import_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED'))
);

CREATE INDEX ix_template_import_workspace ON template_import_job (workspace_id, created_at DESC);
CREATE INDEX ix_template_import_open ON template_import_job (updated_at) WHERE status IN ('PENDING', 'RUNNING');
