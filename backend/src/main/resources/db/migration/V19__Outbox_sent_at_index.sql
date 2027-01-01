-- Lets the hourly purge find expired sent rows without scanning the whole table per batch.
CREATE INDEX IF NOT EXISTS idx_outbox_event_sent_at
    ON outbox_event (sent_at)
    WHERE sent_at IS NOT NULL;
