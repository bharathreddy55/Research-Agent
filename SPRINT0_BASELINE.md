# Sprint 0 baseline record

Recorded 16 December 2026 on local `main`, starting from `69dc7ce` (`Publish research jobs through durable outbox`). This record covers workspace and offline checks; it is not a staging or production acceptance report.

## Integrated changes

- Worker attempt IDs, heartbeats, expiry-based recovery, and fenced final writes.
- Append-only report revisions, owned version-specific report/PDF reads, and the existing-database SQL migration in `scripts/migrations/007_report_revisions.sql`.
- Browser progress reconnection, saved-status reconciliation, and explicit notice when Redis Pub/Sub messages may have been missed.
- Nontechnical project report, presentation, and the forward sprint plan.
- README correction withdrawing unsupported mock-benchmark percentages. The old benchmark class is disabled until the labelled evaluation in Sprint 2 replaces it.
- Updated old verifier and failure-path fixtures to the current evidence and structured-report contract. Test-only Mockito subclass configuration avoids the Java 25 sandbox self-attach stall.

## Checks performed

| Check | Result | Scope |
| --- | --- | --- |
| `mvn -q test` | 151 tests, 0 failures, 0 errors, 1 skipped | Offline Java suite, including H2 and test doubles. The skipped test is the legacy mock benchmark. |
| `npm run build` in `frontend/` | Passed | TypeScript compile and production Vite bundle. |
| Clean detached worktree at `0fe0b7e`: `mvn -q -DskipTests package` | Passed | Backend package from committed files only. |
| Clean detached worktree at `0fe0b7e`: `npm ci --offline` then `npm run build` | Passed | Locked frontend dependencies and production build from committed files only. |
| `git diff --check` | Passed | Whitespace check on the integrated change. |
| Presentation ZIP/slide check | Passed | All 67 package entries remained available and slide 10 now says durable progress replay remains. |

## Gates still open

- No browser fault-injection, real provider, PostgreSQL multi-instance, RabbitMQ, Redis outage, or hosted deployment check has been recorded here.
- Redis Pub/Sub still lacks durable event replay; the UI can recover authoritative status and saved steps, not every missed live message.
- Quotation origin is checked, but semantic claim support and source independence still require separate assessment.
- Existing PostgreSQL databases must apply the report-revision migration before the new report behavior is deployed. Previously overwritten drafts cannot be reconstructed.
- Production schema migration discipline, backup/restore, account lifecycle, and hosting choices are scheduled in later sprints.
