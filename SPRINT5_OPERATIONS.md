# Sprint 5 local implementation record — 17 December 2026

The backend now fails closed if the per-user active-run count cannot be read, uses an indexed database count instead of scanning every run, and returns a generic HTTP 500 body. Flyway V4 adds the count index. Restricted liveness/readiness probes and a Docker health check were added. A scheduled monitor logs overdue outbox work, recent failed runs, and monitor query failures as named signals. The [operations runbook](OPERATIONS_RUNBOOK.md) gives deployment, restore, alert, and rollback steps.

The private-pilot baseline is invite-only accounts on one backend instance, with operator-assisted password resets. This is an implementation assumption, not an owner-approved policy. Backend sessions remain in memory. The run limit is an admission count, not a transactionally serialized cap under simultaneous requests from multiple instances.

## Local verification

| Check | Result |
| --- | --- |
| `mvn -q test` | 166 tests, 0 failures, 0 errors. Includes admission failure and redacted 500 response regression checks. |
| `mvn -q -DskipTests package` | Passed. |
| Staging `docker compose config --quiet` with dummy settings | Passed; no containers started. |

The Actuator probe routing was checked with the security filter in a web slice. There has been no live readiness check against PostgreSQL, RabbitMQ, or Redis. The alert log rules and backup commands are documented but have not been connected to an operator or exercised on staging.

## Remaining acceptance gates

- Test the Flyway V4 migration against PostgreSQL, including a restored copy of existing data.
- Connect a staging HTTPS site, database, broker, Redis, provider credentials, backup store, and log alert destination. Exercise health failures and actual backup restore.
- Confirm the release audience, account/recovery policy, backup owner, and data retention/deletion rules. Implement approved deletion and verify backup expiration. Public sign-up and multi-instance sessions are outside the current private-pilot baseline.
- Run the deployed cross-user, logout, CSRF/CORS/cookie, source/trace, PDF, and SSRF acceptance checks from Sprint 6. Local tests alone do not establish hosted behavior.
