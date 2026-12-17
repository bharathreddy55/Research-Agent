# Sprint 3 progress replay record — 17 December 2026

Base commit: `7ad897e` (Sprint 2). This record describes the subsequent local Sprint 3 changes.

## Delivered

- PostgreSQL-backed `run_progress_events` stores ordered per-run progress. The writer locks the run row, increments `last_event_sequence`, commits the event, then sends a Redis wake-up signal.
- The SSE route accepts a validated `after` cursor and checks ownership. The bridge reads committed events in sequence, uses the cursor to avoid duplicate delivery, polls every five seconds if Redis wake-ups are missed, and closes when the owner changes or the session ends.
- The browser carries its last sequence across explicit EventSource reconnects. A `GAP` event marks missing saved history, including retention gaps; normal disconnections trigger snapshot reconciliation without claiming that history was lost. A `REPLAYED` marker prevents a polled terminal state from closing the stream before catch-up finishes.
- Terminal-run events expire after seven days through a scheduled cleanup. Active-run events remain available. Existing PostgreSQL databases need [migration 008](scripts/migrations/008_run_progress_events.sql) before this code is deployed. The event table and index increase database usage until cleanup; frequent readers also add database queries while connected.

## Offline verification

| Check | Result |
| --- | --- |
| `mvn -q test` | 161 tests, 0 failures, 0 errors, 0 skipped across 34 suites before the final internal-gap case was added. |
| Focused `RunProgressEventStoreTest` after the final case | All 3 tests passed, including internal and missing-tail gap detection. The separately rerun API security test passed. |
| Targeted replay and API security coverage | Ordered replay, owner isolation, malformed/future cursor rejection, missing-sequence gaps, active-run retention, logout and session expiry. |
| Frontend production build | Passed. |

## Remaining gates

The browser fault scenarios and multi-instance PostgreSQL/Redis deployment have not been exercised. In staging, interrupt a live stream, reconnect after completion, expire events, revoke ownership, and expire a session; confirm ordered replay, one visible copy of each event, and the gap notice. Run migration 008 before deploying to an existing PostgreSQL database. Sprint 4 connects the selected hosted services and migration process.
