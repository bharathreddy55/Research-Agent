-- Apply before deploying durable SSE replay to an existing PostgreSQL database.
ALTER TABLE runs ADD COLUMN IF NOT EXISTS last_event_sequence bigint NOT NULL DEFAULT 0;
CREATE TABLE IF NOT EXISTS run_progress_events (
    run_id varchar(64) NOT NULL REFERENCES runs(id) ON DELETE CASCADE,
    sequence bigint NOT NULL,
    payload_json text NOT NULL,
    created_at timestamptz NOT NULL,
    PRIMARY KEY (run_id, sequence)
);
CREATE INDEX IF NOT EXISTS idx_progress_created ON run_progress_events (created_at);
