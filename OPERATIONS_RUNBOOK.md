# Operations runbook (draft for a private pilot)

This runbook assumes one Java backend instance behind an HTTPS reverse proxy, plus a managed PostgreSQL database, RabbitMQ, and Redis. The frontend and backend must share a site for the current SameSite cookie policy. The deployment owner must fill in the actual hostnames, credentials, backup location, alert destination, and on-call contact before hosting users.

## Accounts and sessions

Provision invited users as lowercase usernames with BCrypt hashes in `AUTH_USERS_JSON`. Use `scripts/hash-password.ps1`; never commit the JSON or plaintext password. To revoke or rotate an account, change the secret and restart the single backend. A restart invalidates all in-memory sessions. Password recovery is an operator-assisted reset. Multiple backend replicas require shared sessions or sticky routing plus a tested stream/reconnect policy before use. Public registration is not implemented.

## Deploy and verify

1. Record the current image digest or commit, Flyway schema version, database backup ID, and previous image. Confirm HTTPS routing, exact `AUTH_ALLOWED_ORIGINS`, `AUTH_COOKIE_SECURE=true`, and private service networks. The staging Compose file binds the app only to loopback.
2. Take a PostgreSQL backup and restore it into a separate staging database. Run the candidate image there so Flyway applies migrations. Verify schema version and a small report retrieval. Never set `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true` without the reviewed legacy-schema procedure in README.
3. Deploy the candidate image. Probe `GET /actuator/health/liveness` and `GET /actuator/health/readiness` locally. Readiness checks application state, PostgreSQL, RabbitMQ, and Redis. Only these two probe paths are public; other Actuator paths are denied by the security filter. Do not expose backend port 8085 or these probes directly to the internet.
4. Sign in through the real HTTPS site, create a small run, confirm stream/reconnect, retrieve its report and PDF, and verify sign-out. Watch logs and queue depth for at least one worker lease period.

## Backups and restore practice

The database contains runs, evidence, reports, progress, outbox intents, and worker leases. Arrange encrypted PostgreSQL backups with the database operator, with a daily backup and a tested point-in-time recovery option if the provider offers it. Keep backup access separate from application credentials. The operator chooses retention and location with the data owner. RabbitMQ messages are recoverable from the committed outbox; Redis holds transient delivery/session-adjacent state, but the current login session itself is in backend memory.

Example commands for a *separate* test database (supply credentials through a secure secret store or an interactive prompt):

```sh
pg_dump --format=custom --no-owner --file=research-agent.backup "$SOURCE_DATABASE_URL"
createdb research_agent_restore_check
pg_restore --no-owner --no-acl --dbname="$RESTORE_DATABASE_URL" research-agent.backup
psql "$RESTORE_DATABASE_URL" -c 'select installed_rank, version, success from flyway_schema_history order by installed_rank;'
```

Run the candidate app against the restored database and verify a saved run, evidence, report, and PDF. Record restore duration and the backup timestamp. Do not restore over the live database as a routine rollback.

## Signals and response

- Readiness failing: inspect PostgreSQL, RabbitMQ, and Redis connectivity, then application startup/Flyway logs. Liveness failing indicates the process or HTTP server is unavailable.
- `operations_signal=outbox_overdue`: a pending or claimed publication intent is over ten minutes old. Inspect broker availability, publisher confirms, and outbox claim expiry. Alert when this signal appears for two consecutive monitor intervals.
- `operations_signal=recent_failed_runs`: at least one run failed in the last fifteen minutes. Inspect run failure reasons and provider/broker errors; alert on a sustained rise, not a single expected user cancellation.
- `operations_signal=monitor_query_failed`: the monitor could not read the database; alert immediately. The monitor logs counts and signal names, without report text or credentials.

The app emits these log signals every 60 seconds by default. Configure collection, routing, thresholds, and a tested notification destination in the hosting platform; no notification service is connected in this repository. Queue depth and database storage/backup failures also need provider-level alerts.

## Rollback

Stop new deployment traffic and return to the recorded previous image. Flyway migrations are forward-only in this project. If the old image cannot read the migrated schema, restore the predeploy backup into a **new** database and point the old image there after checking what writes occurred since backup. Reconcile or replay accepted new work before switching traffic. Keep the failed database intact for diagnosis. Verify readiness and a saved report after traffic moves.

## Retention and updates

Progress events currently have a seven-day cleanup path. Runs, reports, saved source text, evidence, trace data, and account identifiers remain in PostgreSQL indefinitely until the owner approves a retention/deletion policy and an implementation is verified. Do not promise deletion or set backup retention without that decision. Review Maven and container base-image updates monthly, rebuild pinned release artifacts, run Java tests and staging acceptance, and record image digests. Rotate provider, database, broker, Redis, and account secrets on a documented schedule and after exposure.
