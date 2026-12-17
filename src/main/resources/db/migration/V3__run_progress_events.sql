-- Kept in sync with scripts/migrations/008_run_progress_events.sql for existing databases.
ALTER TABLE runs ADD COLUMN IF NOT EXISTS last_event_sequence bigint NOT NULL DEFAULT 0;
CREATE TABLE IF NOT EXISTS run_progress_events (
    run_id varchar(64) NOT NULL REFERENCES runs(id) ON DELETE CASCADE,
    sequence bigint NOT NULL,
    payload_json text NOT NULL,
    created_at timestamptz NOT NULL,
    PRIMARY KEY (run_id, sequence)
);
CREATE INDEX IF NOT EXISTS idx_progress_created ON run_progress_events (created_at);
-- Hibernate-created Sprint 3 tables did not declare this database foreign key.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE contype = 'f'
          AND conrelid = 'run_progress_events'::regclass
          AND confrelid = 'runs'::regclass
    ) THEN
        ALTER TABLE run_progress_events
            ADD CONSTRAINT fk_run_progress_events_run
            FOREIGN KEY (run_id) REFERENCES runs(id) ON DELETE CASCADE;
    END IF;
END $$;
