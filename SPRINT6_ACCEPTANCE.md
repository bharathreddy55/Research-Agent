# Sprint 6 acceptance record — in progress

**Candidate:** current local `main` with the checks below. Record the deployed commit, image digest, staging URL, Flyway schema version, provider configuration, test run IDs, operator, reviewer, and date when a staging deployment exists.

## Verified in this workspace

| Check | Result | Limit |
| --- | --- | --- |
| Frontend TypeScript and production build | Passed | Does not exercise the browser or backend. |
| Frontend Oxlint | Passed with no warnings | Static checks only. |
| Paginated history change | Frontend production build and lint passed; Java package and `RunServiceTest` passed. With 21 disposable local runs and five existing runs, the browser showed 20 initially and all 26 after “Load older runs,” with no duplicate rows. | Synthetic local data; hosted behavior remains pending. |
| Saved report versions | Owner-scoped version listing, versioned report selection, and matching PDF link added. Browser selection switched between v1 and v2 content; both PDF endpoints returned 200 with PDF bytes, and extracted text showed the corresponding saved title and body. The v2 PDF was rendered visually. | Synthetic local reports; real-provider and hosted PDF behavior remain pending. |
| Java regression suite after failure handling fix | 168 tests, 0 failures, 0 errors | Tests do not replace a hosted run. |
| Saved fixture evaluation | Passed: 7 synthetic cases; 6 quote matches, 5 valid rendered selections, 2 exact selections, 3 uncertainty labels | Hand-authored fixtures, not real-provider accuracy. |
| Local Compose startup | PostgreSQL 16, RabbitMQ, Redis, backend, and frontend started with disposable credentials; Flyway applied V1–V4 on a fresh database | Local HTTP stack with an explicit mock LLM; not hosted HTTPS or real-provider acceptance. |
| Local API smoke | Readiness 200; other Actuator endpoint and anonymous history 401; Alice created/read a run; Bob's run, report, trace, sources, claims, PDF, and history denied; logout revoked access | Checked via HTTP API, not a browser. |
| Saved progress replay | A controlled provider-failed run retained six ordered events; reconnecting with a cursor omitted the previously delivered event | Local test of terminal replay only; live disconnect during a running job is pending. |
| Queued-run browser reload | With RabbitMQ paused, a new PENDING run appeared in the dashboard. Reload automatically reopened its run panel and reconnected the progress stream; queued cancellation persisted after another reload. RabbitMQ was restarted afterward. | Local queued run only; an in-flight provider call and hosted reconnect remain pending. |
| Cancelled usage refresh | A cancelled run now displays its recorded usage and offers a refresh action that reloads saved run details. This allows the user to check counters after an in-flight provider call returns. | Frontend build and lint only; a real in-flight cancellation remains pending. |
| Partial run-detail failures | The dashboard retains previously loaded trace, source, and claim data when one detail request fails, shows a load error, and offers a retry action. | Frontend build and lint only; failure injection in a browser remains pending. |
| Older run status refresh | Detail fetches and progress reconciliation update the matching loaded history row, including rows beyond the first page. | Frontend build and lint only; a long-running older run remains to be exercised in a browser. |
| Web reader DNS rebinding | The connection transport validates every address it may connect to, rather than trusting a separate earlier DNS lookup. A regression test changes a hostname from a public address to loopback between validation and connection and confirms the request is blocked. Embedded URL credentials are also rejected. The full Java suite passed: 170 tests, 0 failures, 0 errors. | Local regression suite only; hosted egress rules and a controlled rebinding test remain pending. |
| Lost worker lease propagation | Web reading, both search providers, and the orchestrator now propagate lease-loss exceptions to the worker. Targeted tests cover the connection-time DNS resolver, fallback search, and orchestration boundary. The full Java suite passed: 173 tests, 0 failures, 0 errors. | Local regression tests; a live provider call overlapping lease expiry remains pending. |
| Local report file failure | Completion progress no longer announces a disk path. The run records a local path only after a successful write; when a file cannot be saved, the CLI prints the complete Markdown report. Regression tests cover successful and failed writes plus the CLI fallback. The full Java suite passed: 175 tests, 0 failures, 0 errors. | Local tests only; hosted filesystem behavior remains pending. |
| Rebuilt failure path | A fresh local run failed when search providers were unavailable; its saved failure reason and terminal event used the controlled public message | No real-provider success is claimed. |
| Served frontend bundle | Nginx returned the rebuilt JavaScript containing the corrected failed-run message | Authenticated visual recheck after the backend session reset remains pending. |
| Backup restore | `pg_dump` and `pg_restore` into a separate local PostgreSQL database succeeded; restored schema v4, one run, six events, and one outbox row | Local restore, not the managed staging backup service. |
| Readiness fault check | Stopping local Redis changed readiness from 200/UP to 503/DOWN; restarting Redis restored 200/UP | Local service failure only; hosted routing and alert delivery remain pending. |
| Broker outage and recovery | With RabbitMQ stopped, two new runs remained in the durable outbox. After restart, the active run was delivered and failed truthfully because search was unavailable. The cancelled run stayed CANCELLED and the worker skipped its delivered job. | Local Compose check with mock LLM and no search-provider key; hosted recovery is pending. |
| Local browser review | Signed-in dashboard rendered at a 520 px viewport; history, pipeline, tabs, and trace table were inspected. The document width was 505 px, below the 520 px viewport. The trace table and pipeline scroll within their cards. The rebuilt failed-run empty state was confirmed. | Broader accessibility and hosted behavior remain pending. |
| Desktop keyboard review | At a 1280 px viewport, the signed-in dashboard laid out the form and run details side by side. Enter selected a past run and changed to Step Traces. After rebuilding, the depth choices had a shared accessible label, and a failed run displayed its status and saved reason. The narrower viewport still contained the failure panel within its card. | Screen reader operation and hosted behavior remain pending. |
| Local browser account switch | Alice's five runs were visible. After sign-out, Bob signed in and saw an empty history with none of Alice's run content. Bob then signed out. | Local disposable accounts; hosted cookie, expiry, and cross-account checks remain pending. |

The frontend review fixed a stale run-detail response replacing the currently selected run, cleared prior run content on selection, kept the current run visible when a new-run request fails, removed an unverified “engine online” claim, restricted source links to HTTP(S), made run history keyboard-operable, labelled form controls and selected views, and made the main layout and wide content scroll on narrow screens. Build and lint verify the code compiles; desktop, keyboard, and hosted browser checks remain pending.

The local browser review also exposed a failed-run empty state that claimed a report was still generating. The frontend now distinguishes failed, cancelled, completed-without-report, and in-progress runs. The worker now maps unexpected exceptions to a fixed public failure reason so exception text is not stored or sent in progress events; a regression test uses a secret-like exception message.

The broker recovery check exposed private research queries in worker and search logs. Worker, search, web-reader, event publisher, PDF, planner, SSE bridge, and monitor logs now omit query text, full URLs, event text, and raw exception messages. Web-reader failure responses and unexpected worker failures use fixed messages; regression tests cover exception text in both paths.

The dashboard now exposes older run history through a paginated “Load older runs” control, deduplicates rows when a new run shifts page boundaries, and reports history loading errors with a retry action. The backend orders equal timestamps by run ID for stable pagination. Local browser pagination was verified with 26 runs.

The dashboard now lists the saved report versions for the selected run. Selecting a version loads its own content, and the PDF action requests that same version. The version list is scoped to the run owner and uses stored version numbers, so older histories with gaps remain navigable. The previous-revision text view remains available for comparisons. Local browser selection, versioned PDF responses, and PDF text were verified using two disposable saved versions.

The browser fixture inserted 21 clearly named runs and two reports into the local database. After verification, both reports and all 21 fixture runs were deleted; database counts confirmed zero remaining fixture rows and the original five Alice runs remained. The dashboard was reloaded to clear the fixture from view.

The local browser account-switch check confirmed that signing out of Alice and into Bob cleared Alice's history from the dashboard. Docker Desktop had stopped before this check; it was restarted, the existing Compose stack was brought back up, and readiness returned 200 before the browser check.

The dashboard now reopens the newest unfinished run after a reload and fetches its saved detail while the progress stream reconnects. The queued-run browser check exposed copy that claimed a report was generating while the run was still PENDING; queued and in-progress empty states now describe their actual status.

Cancelled runs can receive final usage after the cancellation event closes the progress stream. The dashboard now shows recorded usage and a refresh control in the cancelled-run panel.

Run-detail requests now report partial failures and leave previously loaded data visible. A retry action refreshes the run status, trace, sources, and claims, so a temporary API failure does not look like an empty research result.

When an active run is older than the first history page, its status is still refreshed in the loaded history list as details or the progress stream reconcile with the server.

The web reader now uses a checked DNS resolver inside its HTTP connection manager. Automatic redirects and retries remain disabled; each redirect passes URL and connection-time address validation. This closes the gap where the previous HTTP client could resolve a different address after the preliminary SSRF check.

Lease-loss signals now pass through provider and orchestration error handlers without becoming ordinary fetch failures or a new failed research result. The worker can discard stale work under its existing lease handling path.

Local Markdown saving is now reported separately from research completion. A failed local write does not fabricate a saved path, and the CLI prints the full report so the user can still retain it.

The desktop keyboard review prompted a visible run status and saved failure reason in the detail panel, plus a fieldset legend for the depth choices. These were rechecked in the rebuilt browser bundle.

## Staging acceptance matrix

Mark each row PASS or FAIL only after observing it in the deployed environment. Attach screenshots, response IDs, run IDs, and relevant logs without credentials or private source text.

| Scenario | Required observation | Status |
| --- | --- | --- |
| Migration and health | Candidate starts on fresh and restored PostgreSQL; Flyway reaches V4; liveness and readiness pass, and readiness fails when a required service is unavailable | PENDING |
| Two-account login and ownership | Both invited users sign in; each sees only their own runs; other user's run, trace, sources, claims, report, PDF, and stream return denial | PENDING |
| New run and reconnect | Run commits, queues, streams ordered progress; browser disconnect/reload resumes without duplicate or missing saved events | PENDING |
| Cancellation | Queued and active cancellation persist; no new model/search call starts after cancellation checkpoint; final usage is shown after any in-flight call returns | PENDING |
| Terminal outcomes | Completed, provider-failed, and source-empty runs show truthful status and useful failure/empty-state text | PENDING |
| Evidence and revisions | Saved quotation passage matches the source snapshot; evidence caveats are visible; v1 and v2 report retrieval work where revisions exist | PENDING |
| PDF | Current and versioned PDFs download, preserve report structure, and cannot fetch internal URLs during rendering | PENDING |
| Logout and session loss | Sign-out and expiry revoke API and live-stream access; a new sign-in does not inherit the old user's data | PENDING |
| Browser and accessibility | Desktop and narrow mobile layouts, keyboard navigation, focus indication, labels, tables, long source text, and error states are checked in a browser | PENDING |
| Real-provider evaluation | Frozen runs and source snapshots are reviewed with support labels and rationales; publish denominators and limitations | PENDING |
| Recovery | Backup restores into a separate database; a bad image can roll back with the schema constraints documented in the runbook | PENDING |

## Release decision

**Not accepted for a hosted pilot yet.** The local stack uses an explicit mock LLM and has no real search-provider key; its sample run correctly ended in FAILED when searches were unavailable. An operator must provide the staging services and HTTPS route, two test accounts, provider credentials, backup location, and alert destination. The owner must approve the account/recovery and retention policy recorded in [Sprint 5](SPRINT5_OPERATIONS.md). No real-provider accuracy figure or browser acceptance is claimed from the synthetic fixture.

**Next owner inputs:** choose an HTTPS staging deployment and provide real AI/search provider keys through environment secrets. The local Docker stack and disposable two-account setup are now running. Keep keys out of chat and Git.
