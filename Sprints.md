# ResearchAgent completion plan

Updated 16 December 2026. This replaces the older checklist that marked the prototype as launched. A feature existing in code is separate from browser, real-service, and production verification.

## Definition of complete

**Private pilot:** Invited users can sign in, submit a real research request, follow or recover progress, inspect evidence and saved report versions, cancel work, and download a PDF. The full path works against chosen hosted services. Failures are observable, and research-quality claims are limited to what has been measured.

**Public release:** The pilot criteria plus an owner-approved account lifecycle, controlled migrations, backups and restore practice, monitoring, security review, and a release/rollback procedure. Public sign-up is a product decision; invite-only access can also be a deliberate public-release policy.

The seven-agent pipeline, React dashboard, Java API, local accounts, ownership checks, PDF isolation, outbox, worker lease, cancellation, report revisions, and reconnecting progress UI exist in the workspace. Quotation matching does not establish factual support or source independence. Ordered progress events now persist in PostgreSQL and replay through authorized SSE cursors; browser and hosted-service verification remain open.

## Sequence

Assumption: one primary developer with owner review and service access. These are effort ranges, not promised calendar dates. Record implementation, offline checks, browser checks, and hosted-service checks separately. A sprint is done only when its exit criteria have evidence.

**Current status:** Sprint 0 is complete for the offline baseline. The committed code passed 151 Java tests with one intentionally skipped legacy benchmark, a local frontend build, and backend/frontend builds from a clean detached worktree. See [the baseline record](SPRINT0_BASELINE.md). Hosted-service and browser gates remain in their assigned sprints.

**Sprint 1 update:** Source-family and evidence-label implementation has offline acceptance: 158 Java tests passed with the then-skipped legacy benchmark, and the frontend build passed. See [the evidence record](SPRINT1_EVIDENCE.md). Browser, real-report PDF, and hosted-service acceptance remain for Sprint 6.

**Sprint 2 update:** The old mock benchmark is removed. [Versioned synthetic fixtures](evaluation/v1/README.md) now reproduce quotation, citation, selection, and uncertainty checks without network access. They are harness validation, not a real-world accuracy estimate. See [the evaluation record](SPRINT2_EVALUATION.md). A reviewed live-provider dataset is still needed for the Sprint 6 acceptance gate. Sprint 3 durable progress is next.

**Sprint 3 update:** PostgreSQL now stores ordered run progress with cursor-based replay. Redis is a wake-up signal, and streams poll the event log to recover missed signals. The frontend sends its last sequence after reconnecting and shows a gap only when retained events are gone. See [the progress record](SPRINT3_PROGRESS.md). Browser fault and hosted multi-instance checks remain open; Sprint 4 service integration is next.

**Sprint 4 update:** Flyway migrations, backend schema validation, configurable Compose credentials, and frontend API-origin build wiring are implemented locally. See [the integration record](SPRINT4_INTEGRATION.md). The Docker engine, a staging database, and provider credentials were unavailable in this workspace, so migration-on-existing-data, hosted queue/replay, and real-report acceptance remain open. Sprint 4 is not yet accepted as a live-service milestone.

| Sprint | Effort estimate | Outcome | Depends on |
| --- | --- | --- | --- |
| 0. Baseline | 2–3 days | Reproducible, reviewable starting point | Current workspace |
| 1. Evidence and labels | 1–2 weeks | Reports say exactly what evidence proves | Sprint 0 |
| 2. Research evaluation | 1–2 weeks | Reproducible quality assessment | Sprint 1 |
| 3. Durable progress | 1–2 weeks | Ordered replay after disconnection | Sprint 0 |
| 4. Service integration | 1–2 weeks | Hosted services and schema migrations work together | Sprints 0 and 3 |
| 5. Security and operations | 1–2 weeks | Safe hosting, accounts, backup, observability | Sprint 4 |
| 6. Acceptance | 1 week | Real end-to-end pilot gate passes | Sprints 1–5 |
| 7. Release | 3–5 days | Chosen pilot or public release is live | Sprint 6 |

### Sprint 0 — Establish a trustworthy baseline

**Work:** Review and integrate the current uncommitted worker-lease, report-revision, frontend-reconnect, report, and presentation changes. Run existing backend and frontend checks from a clean checkout. Resolve failures. Record the exact branch/commit, migration needs, and known limits. Align README and review status with actual behavior.

**Exit:** A fresh checkout builds with documented commands; changes are reviewable in commits; existing databases have a report-revision migration path; no document calls an unverified feature released. A clean build alone does not satisfy live-service gates.

### Sprint 1 — Make evidence and user labels honest

**Work:** Complete finding 2's source-family/uncertainty acceptance. Review every “Verified,” confidence, and citation label in the UI, PDF, API, README, and presentation. Qualify any label that implies factual truth or independent corroboration when only quotation origin and candidate links were checked. Define a separate, inspectable support/independence assessment before automatic `VERIFIED`; otherwise keep claims unverified. Preserve snapshots, quote spans, and manifests through report revisions.

**Exit:** Fabricated, altered, copied, and same-publisher evidence cannot become verified through hostname counting or a valid citation number. Users can inspect the saved passage and the reason for uncertainty. A reviewer approves the wording of one full report and PDF.

### Sprint 2 — Measure research quality honestly

**Work:** Address finding 9. Reclassify the mock 10-question suite as a pipeline smoke check and remove unsupported verification percentages from product claims. Create a versioned evaluation set with saved questions, source snapshots, expected evidence labels, generated outputs, and a scoring guide. Score quotation provenance, citation correctness, claim support, uncertainty handling, and completeness separately. Use human review where code cannot determine support or truth. Save provider/configuration and run artifacts for live evaluations.

**Exit:** Another developer can reproduce the offline evaluation from fixtures and understand each score. No public accuracy percentage appears without traceable inputs, outputs, labels, method, and run date. Failures become actionable issues instead of passes.

### Sprint 3 — Recover progress after a connection break

**Work:** Keep the frontend's separated connection/run state and bounded retries. Store ordered per-run events durably in PostgreSQL with a monotonic sequence and retention rule. Stream committed events; provide authorized replay from a validated cursor, deduplicate delivery, and reconcile with the authoritative run snapshot. When events have expired, show an explicit gap. Close streams on logout, session expiry, and lost ownership.

**Exit:** A network drop does not end the job; completion during disconnection appears after reconnect; replayed events are ordered and shown once; session expiry leaves the authenticated view. Browser fault checks and backend replay/ownership checks pass. Retention and database growth are documented.

### Sprint 4 — Connect and migrate real services

**Work:** Choose local/managed PostgreSQL or Supabase PostgreSQL. Wire the Java backend with secret-managed settings and SSL; the browser uses the backend API, never database credentials. Put schema changes under versioned migrations, including `scripts/migrations/007_report_revisions.sql`, and stop relying on Hibernate `ddl-auto: update` in deployment. Connect RabbitMQ and Redis with non-demo credentials. Set production `VITE_API_ORIGIN`, `AUTH_ALLOWED_ORIGINS`, HTTPS, and cookie settings. Connect AI and search credentials through the host's secret store. Create staging with the intended topology.

**Exit:** A staging run persists, queues, streams, finishes, and returns report/PDF. Broker outage/restart, database restart, duplicate delivery, and lease expiry behave as designed. A migration succeeds on a copy of existing data, and restore is demonstrated. Supabase, if chosen, provides PostgreSQL only; RabbitMQ, Redis, login, and the worker remain separate.

### Sprint 5 — Secure and operate the hosted application

**Local update:** Indexed, fail-closed run admission; generic 500 responses; restricted health probes; outbox/failure log signals; and a [draft operations runbook](OPERATIONS_RUNBOOK.md) are in place. See [the Sprint 5 record](SPRINT5_OPERATIONS.md). Hosted security, backup/restore, alert delivery, and owner policy approval remain open.

**Work:** Decide whether accounts remain invite-only or need self-service sign-up and recovery. Implement the chosen lifecycle and a session strategy for the selected number of backend instances. Review CSRF, CORS, cookies, secrets, ownership, PDF isolation, web-fetch SSRF controls, and trace/source-text access in the deployed configuration. Add readiness checks, structured logs, alerts for failed jobs and outbox backlog, database backups, a restore runbook, and retention/deletion rules. Document dependency/image updates.

**Exit:** A user cannot read another user's run, replay, source, trace, report, or PDF. Logout/session loss revokes live access. Operators can detect a stuck job, restore a backup, and roll back a bad deployment. The owner approves account and retention policy.

### Sprint 6 — End-to-end acceptance

**Local update:** Frontend run switching, source links, keyboard controls, and narrow-screen layout were improved. The build, lint, and synthetic evaluation pass. A local Compose stack passed fresh Flyway V4 migration, two-account API ownership, progress replay, backup restore, and a Redis readiness failure/recovery check. The [Sprint 6 acceptance matrix](SPRINT6_ACCEPTANCE.md) keeps hosted HTTPS, browser, and real-provider scenarios pending.

**Work:** On staging with real providers and two accounts, exercise sign-in; a new run; live stream; disconnect/reconnect; cancellation; completed, failed, and source-empty runs; saved evidence; report revisions; PDF; logout; and cross-user denial. Check main browser layouts and accessibility. Run the labelled evaluation from Sprint 2 and publish only supported conclusions. Fix release-blocking defects and rerun affected scenarios.

**Exit:** An acceptance record links the commit, environment, migration version, check results, browser observations, known limits, and owner approval. The private-pilot definition is met without manual database edits during normal use.

### Sprint 7 — Release and observe

**Work:** Deploy the accepted build, apply migrations through the release procedure, verify health and a small real run, watch queue/worker/API errors, and retain a known-good rollback target. Provide invited users an onboarding guide and operators a runbook. Complete any public account and policy decisions from Sprint 5 before public release.

**Exit:** The chosen audience can use the hosted product, the operator for each service is known, and the team can recover from a failed run or deployment. Capture pilot feedback as a new backlog.

## Owner decisions and access

Engineering can proceed through Sprints 0–3 while these are decided; Sprint 4 cannot finish without them.

1. **Release target:** private pilot or public release, and initial users.
2. **Hosting/domains:** location of website and long-running Java backend/worker.
3. **Database:** local/managed PostgreSQL or Supabase PostgreSQL, with secure connection access. No Supabase project is connected yet.
4. **Other services:** RabbitMQ/Redis operator and AI/search provider credentials.
5. **Accounts/data:** invite-only or self-service access, recovery requirements, retention, and backup owner.

Keep credentials out of Git and the browser bundle. Use local/staging substitutes until the decisions are made, and keep unresolved choices visible.
