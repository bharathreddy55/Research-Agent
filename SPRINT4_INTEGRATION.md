# Sprint 4 integration record — 17 December 2026

## Implemented locally

- Flyway now owns PostgreSQL schema changes through `V1` (fresh schema), `V2` (report revisions), and `V3` (progress events). Hibernate uses `ddl-auto: validate` outside the in-memory local/test profiles. The earlier manual 007/008 scripts remain as historical references.
- Existing Hibernate-created databases have a one-time, explicit Flyway baseline path. This requires a reviewed schema and tested backup before setting `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true` for one startup. It defaults to `false`.
- Local Compose reads database, RabbitMQ, and Redis credentials from the ignored environment file. RabbitMQ now has a named data volume. The frontend Docker build accepts `VITE_API_ORIGIN`.
- A staging Compose file binds frontend/backend to loopback and accepts external database, broker, Redis, account, and provider settings. Its public HTTPS reverse proxy, chosen domains, and secret store must be supplied by the deployment operator.
- Standalone CLI mode now avoids starting broker and SSE listeners, closes the Spring context after the command, and returns Picocli's exit status.

## Verification

| Check | Result |
| --- | --- |
| `mvn -q test` | 162 current tests, 0 failures, 0 errors, 0 skipped across 34 suites. Tests use H2 with Flyway disabled and do not validate PostgreSQL migration SQL. |
| `mvn -q -DskipTests package` | Passed; the executable JAR contains `V1`–`V3`, Flyway Core, and the PostgreSQL database module. |
| `docker compose ... config --quiet` | Local and staging files parsed with dummy environment values. No containers were started. |
| Frontend build with a test HTTPS API origin | Passed; the built bundle contained the supplied origin. |
| Local CLI `--help` from the packaged JAR | Exited with code 0 and closed H2 without RabbitMQ/Redis connection retries. |

## Deployment gates still open

The Docker engine was unavailable and `psql` was not installed here. No external PostgreSQL, RabbitMQ, Redis, HTTPS domain, or provider credentials were connected. A staging operator must supply those values, test Flyway against an empty PostgreSQL database and a restored copy of existing data, verify the API and frontend through HTTPS, and exercise queue outages/restart, duplicate delivery, lease expiry, progress replay, report retrieval, and PDF download. This sprint has local implementation but is **not accepted as a live-service milestone**.
