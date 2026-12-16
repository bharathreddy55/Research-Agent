-- Apply once to an existing PostgreSQL database before deploying append-only report saves.
-- Existing report rows retain their version. Earlier overwritten drafts cannot be recovered.
DO $$
BEGIN
    ALTER TABLE reports ADD COLUMN IF NOT EXISTS revision_state varchar(16);
    UPDATE reports SET revision_state = 'FINAL' WHERE revision_state IS NULL;
    IF EXISTS (
        SELECT 1 FROM reports GROUP BY run_id, version HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION 'Duplicate (run_id, version) report rows must be resolved before adding the constraint';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_reports_run_version' AND conrelid = 'reports'::regclass
    ) THEN
        ALTER TABLE reports ADD CONSTRAINT uq_reports_run_version UNIQUE (run_id, version);
    END IF;
END $$;
