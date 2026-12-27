ALTER TABLE app_template ADD COLUMN workspace_id UUID REFERENCES workspace (id) ON DELETE CASCADE;
ALTER TABLE app_template ADD COLUMN visibility VARCHAR(10) NOT NULL DEFAULT 'PUBLIC';
ALTER TABLE app_template ADD COLUMN source_type VARCHAR(10) NOT NULL DEFAULT 'BUILTIN';
ALTER TABLE app_template ADD COLUMN source_repo VARCHAR(200);
ALTER TABLE app_template ADD COLUMN source_ref VARCHAR(200);
ALTER TABLE app_template ADD COLUMN source_path VARCHAR(500);
ALTER TABLE app_template ADD COLUMN created_by UUID REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE app_template
    ADD CONSTRAINT ck_app_template_visibility CHECK (visibility IN ('PRIVATE', 'REVIEW', 'PUBLIC'));
ALTER TABLE app_template
    ADD CONSTRAINT ck_app_template_source CHECK (source_type IN ('BUILTIN', 'UPLOAD', 'GITHUB'));
ALTER TABLE app_template
    ADD CONSTRAINT ck_app_template_builtin_scope CHECK ((source_type = 'BUILTIN') = (workspace_id IS NULL));

ALTER TABLE app_template DROP CONSTRAINT IF EXISTS app_template_name_key;
ALTER TABLE app_template DROP CONSTRAINT IF EXISTS uk_app_template_stable_key;
DROP INDEX IF EXISTS uk_app_template_stable_key;
CREATE UNIQUE INDEX uk_app_template_workspace_name ON app_template (workspace_id, name) NULLS NOT DISTINCT;
CREATE UNIQUE INDEX uk_app_template_workspace_key ON app_template (workspace_id, stable_key) NULLS NOT DISTINCT;
CREATE INDEX ix_app_template_visibility ON app_template (visibility);

ALTER TABLE template_versions ADD COLUMN status VARCHAR(12) NOT NULL DEFAULT 'PUBLISHED';
ALTER TABLE template_versions
    ADD CONSTRAINT ck_template_version_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'DEPRECATED'));
ALTER TABLE template_versions ADD COLUMN created_by UUID REFERENCES users (id) ON DELETE SET NULL;
