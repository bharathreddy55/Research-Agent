# Remaining work to reach a private pilot

Status checked against the repository on 21 December 2026. The local Docker stack, ownership checks, durable job queue, progress replay, report history, PDF generation, and basic browser flows have been exercised. The latest recorded full Java suite passed 175 tests; frontend build and lint passed. These are local results. The owner selected the [₹0 Oracle plan](ZERO_COST_STAGING_PLAN.md); its one-origin Compose overlay and Caddy configuration validate locally, but no hosted staging site or reviewed real-provider research run has been accepted. The working assumption is an invite-only pilot with one backend instance, as described in [the operations record](SPRINT5_OPERATIONS.md).

## 1. Inputs the project owner or operator must supply

- [ ] Create an Oracle Always Free Arm VM and one free DNS hostname for the chosen pilot path. Identify who operates it and who receives incidents. Capacity and an account verification hold are outside the repository's control.
- [ ] Provision PostgreSQL, RabbitMQ, and Redis as private containers on that VM with unique secrets and persistent PostgreSQL/RabbitMQ volumes. Supabase remains an optional later PostgreSQL provider; no Supabase project is currently connected.
- [ ] Supply a real AI provider credential and a search provider credential through the hosting secret store. Keep them out of Git, chat, and frontend variables. The current local stack uses an explicit mock model and lacks a working live search provider.
- [ ] Provide two disposable invited test accounts and agree on account creation, password reset, and revocation for the pilot.
- [ ] Choose the backup location and retention period, alert destination, and on-call contact.
- [ ] Decide how long runs, reports, source snapshots, traces, account identifiers, and backups should be kept; approve a deletion policy. Only terminal progress events currently have an automatic seven-day cleanup path.

## 2. Staging deployment — developer and operator

- [ ] Deploy a single backend and frontend behind HTTPS, connected to the private PostgreSQL, RabbitMQ, and Redis containers. Configure `VITE_API_ORIGIN` at frontend build time; use the same HTTPS origin in `AUTH_ALLOWED_ORIGINS`, set `AUTH_COOKIE_SECURE=true`, and verify the session cookie. Use [the base Compose file](docker-compose.yml), [the one-origin overlay](docker-compose.staging.free.yml), and [the runbook](OPERATIONS_RUNBOOK.md).
- [ ] Store all service and provider credentials in deployment secrets. Keep backend, database, broker, and Redis ports off the public internet.
- [ ] Restore a PostgreSQL backup into a separate staging database and start the candidate image against it. Verify Flyway V1–V4 or follow the reviewed one-time baseline procedure for an older schema. Record the deployed commit, image digest, schema version, backup ID, and rollback image.
- [ ] Connect log collection and alerts for readiness, overdue outbox work, failed-run spikes, monitor-query failure, queue depth, and backup failures. Send a test notification to the actual recipient.

## 3. Hosted end-to-end acceptance — developer and reviewer

- [ ] Confirm liveness/readiness, including a controlled dependency failure and recovery.
- [ ] Sign in as two users. Verify that each sees only their own runs and that cross-user run, stream, trace, sources, claims, report versions, and PDF requests are denied. Check logout, session expiry, CSRF, CORS, and cookie behavior through the real HTTPS site.
- [ ] Complete a small run using real AI and search providers. Confirm ordered progress, saved source snapshots and quotations, report retrieval, report revisions where generated, and current/versioned PDF output.
- [ ] Disconnect and reload during an active run. Confirm saved progress replays once, in order, and the dashboard reconciles after a gap. Check queued and active cancellation; refresh final usage after any in-flight call returns.
- [ ] Exercise provider failure, empty search results, source fetch failure, broker outage/recovery, duplicate job delivery, expired worker lease, and a failed deployment rollback. Confirm truthful statuses and no stale worker overwrite.
- [ ] Verify that PDF generation and web reading cannot fetch internal addresses, including redirects and a controlled DNS rebinding case, alongside network egress restrictions.
- [ ] Review desktop and narrow mobile layouts, keyboard and screen reader operation, focus, long source text, and error/retry states. Specifically exercise partial detail failures, an older running history row, and the cancelled-run usage refresh control.
- [ ] Restore a real staging backup into a separate database, retrieve a saved run and PDF, and record recovery time.

Record run IDs, screenshots, response IDs, and redacted logs in [the Sprint 6 acceptance matrix](SPRINT6_ACCEPTANCE.md). Do not mark a hosted row PASS from a local test.

## 4. Research quality gate — reviewer and developer

- [ ] Freeze real-provider outputs and fetched source snapshots for a review set. Have humans label claim support, contradictions, source quality, and shared underlying studies; resolve reviewer disagreements.
- [ ] Measure quotation origin, citation structure, unsupported interpretations, and report usefulness on that set. Publish the sample size, method, configuration, results, and limits. The seven synthetic fixtures are regression checks, not an accuracy estimate.
- [ ] Keep claim support and source independence labelled as unassessed until a trustworthy review method is implemented and validated. Distinct websites alone do not prove independent support.

## 5. Product and operations decisions after the pilot

- [ ] Implement the approved retention/deletion workflow and verify backup expiry. Until then, runs, reports, source text, and traces remain stored indefinitely.
- [ ] If more than one backend instance is needed, add shared sessions or tested sticky routing and make the per-user active-run limit transactionally safe across instances. Recheck stream reconnect and worker ownership under multi-instance load.
- [ ] If PDF export must support larger reports or high concurrency, add a bounded rendering worker with a deadline. The current per-process input/concurrency limits and small PDF cache do not stop a renderer that hangs inside a request.
- [ ] Decide whether public sign-up, self-service password recovery, or automatic restart of partially completed runs is required. None is part of the current single-instance invite-only baseline.
- [x] Replace the outdated [owner checklist](YOUR_SPRINTS.md) and correct the README description of web-reader DNS validation.
- [ ] Refresh the broader project overview after hosted acceptance with the observed provider behavior and pilot results.

**Release gate:** The private pilot is ready only when the staging deployment, two-account security checks, real-provider run, evidence review, backup restore, alert delivery, and the hosted [acceptance matrix](SPRINT6_ACCEPTANCE.md) have been completed and recorded.
