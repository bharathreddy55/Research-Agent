# Build review — 22 October 2026

## Verdict

The project has seven agents. Quotation matching and saved-source provenance are implemented. Source-family grouping now replaces hostname counting; confirming independence and report-level factual support still need separate assessment.

Authentication, PDF resource isolation, cancellation, and report commit ordering have recent regression coverage. Preserve those changes. The next work should establish evidence integrity and reliable execution, with acceptance criteria that describe user-visible behavior.

The original review was based on source inspection. Comment 1 now has offline regression coverage and a frontend build check; browser, live-provider, and deployment checks have not been performed. Budgeting and model pricing are outside this work queue.

## Ordered work queue

| Order | Priority | Finding and location | Required outcome |
|---|---|---|---|
| 1 | P1 | Implemented 22 October: unchecked reader quotations. | Exact/whitespace matching rejects missing quotations; saved snapshot/hash/span metadata and Claims evidence view preserve provenance. See README for policy and limits. |
| 2 | P1 | Implemented 22 October: hostname counting as independent corroboration. | Registrable-domain, configured publisher, and copy grouping; direct quote-grounded links; unconfirmed independence shown and no automatic `VERIFIED`. Focused offline acceptance now covers subdomains, publisher groups, copied text, forged provenance, and distinct candidate families. |
| 3 | P1 | Implemented 22 October: citation IDs alone do not establish statement support. | The model selects claim IDs only; source excerpts, citation numbers, bibliography, and an evidence manifest are application-rendered after snapshot/span validation. Candidate interpretations are explicitly unassessed. Semantic entailment remains future work. |
| 4 | P1 | Implemented 27 October: FallbackSearchService.java manufactured a Wikipedia URL and snippet after empty results. | Empty and unavailable searches now return explicit outcomes with no guessed source. Provider attempts remain in the search trace; a fallback success after an outage is labelled partial. Eight focused regression tests pass. |
| 5 | P1 | Implemented 27 October: RunService.java published before commit. | Run and outbox intent now commit together. A leased dispatcher requires broker confirmation and routing, retries failures, and recovers expired claims. Worker claims reject duplicate messages. Nine focused offline tests pass; PostgreSQL and live RabbitMQ verification remain. |
| 6 | P1 | Implemented 27 October: startup recovery scanned every active run. | Runs now carry a worker/attempt ID, heartbeat, and expiry. Recovery targets expired owned leases only; final writes are fenced and cancellation stays terminal. Focused offline checks pass; PostgreSQL multi-instance behavior remains to verify. |
| 7 | P2 | Report revisions previously updated the existing row and destroyed earlier content. | Addressed: append a new row per revision under the run lock, enforce unique `(run_id, version)`, and allow owned version-specific report and PDF reads. Deploy the existing-database migration. |
| 8 | P2 | Implemented 16 December: event-stream errors previously looked like run completion. | The UI separates connection and run state, retries with capped backoff, and reconciles saved state. Sprint 3 adds ordered PostgreSQL events and authorized cursor replay; expired history is labelled. Offline checks pass; browser and hosted network-fault checks remain. |
| 9 | P1 | Implemented 16 December: the old mock benchmark and unsupported README percentages were withdrawn. | A versioned saved-fixture harness records synthetic questions, snapshots, selections, reviewer labels, and metric definitions. It does not measure real-provider accuracy; reviewed live runs are required before publishing accuracy figures. |

## Orchestration rules

Comment 2 source grouping and comment 3 grounded report rendering are committed. Comment 2 now has focused offline regression acceptance; comment 3's semantic support assessment remains open. Comment 5's focused H2 and broker-double checks pass (20 tests including existing run-service and worker checks). Live PostgreSQL/RabbitMQ behavior and true source independence remain unconfirmed.

1. Finish evidence extraction and provenance before expanding verification, report polish, or agent count.
2. Define acceptance cases before implementation. A successful method return, a class name, and a checked sprint box are insufficient completion evidence.
3. Keep reliability work separate from research evaluation: queue correctness needs failure/race scenarios; research accuracy needs labelled evidence and supported conclusions.
4. Record implementation, offline verification, browser verification, and deployment verification separately. Reopen claims that exceed the available evidence.

## The roast

- **Reader (original finding, now addressed):** asked the model for receipts without checking them. Quotation matching now checks those receipts against saved text.
- **Verifier (original finding, partly addressed):** used different hostnames as separate witnesses. Candidate evidence groups now expose shared domains, configured publishers, and similar text; independence remains unconfirmed.
- **Citation auditor (original finding, addressed at the rendering boundary):** accepted a valid reference number for any sentence. The writer now selects existing evidence IDs; application code renders only saved quotations as citations. Interpretations stay explicitly unassessed.
- **Report history (original finding, now addressed for new revisions):** each new revision has its own row; previously overwritten drafts remain unavailable.
- **Crash recovery (original finding, now addressed for owned runs):** a new worker used to fail another worker's healthy job. Lease expiry and attempt checks now gate recovery and final writes.
- **Benchmark (original finding, now addressed for offline fixtures):** the mock pass signal and unsupported percentages are gone. Seven synthetic cases demonstrate metric behavior; real-provider accuracy remains unmeasured.

Comments 1 through 9 have implementations at the offline level; comment 9's live, human-reviewed measurement remains open. User-facing evidence labels no longer present the legacy confidence score as factual verification. Sprint 3 adds durable replay; browser and hosted-service acceptance remain open. The next task is **Sprint 4: service integration**.
