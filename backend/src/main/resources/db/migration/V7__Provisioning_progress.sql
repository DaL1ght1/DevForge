ALTER TABLE provisioning_job ADD COLUMN progress_stage VARCHAR(30);
ALTER TABLE provisioning_job ADD COLUMN progress_rank SMALLINT NOT NULL DEFAULT 0;
