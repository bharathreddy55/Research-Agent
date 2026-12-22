# Operations runbook (draft for a private pilot)

This runbook supports two staging layouts: a single host running all services in Compose, or one host connected to managed PostgreSQL, RabbitMQ, and Redis. Both use one Java backend instance behind HTTPS. The frontend and backend must share a site for the current SameSite cookie policy. The deployment owner must fill in the actual hostnames, credentials, backup location, alert destination, and on-call contact before hosting users.

The owner chose the [₹0 Oracle Always Free pilot plan](ZERO_COST_STAGING_PLAN.md). It uses one DuckDNS hostname and [the single-origin HTTPS overlay](docker-compose.staging.free.yml). The current container image tags all publish ARM64 manifests; this was checked before preparing the plan. Follow the plan's account and DNS steps first, then use the commands there. The instructions below describe the paid single-host or managed-service alternatives.

## Paid single-host alternative

For the first hosted acceptance pass, use one Ubuntu Droplet with Docker Engine and the Compose plugin. Start with around 4 vCPUs and 8 GiB RAM to leave room for the Java/Node image builds and running services; measure actual usage before resizing. Choose a region close to pilot users. Add an SSH key, monitoring, and a cloud firewall that permits TCP 80/443 from the internet and TCP 22 only from the operator's address. Keep database, RabbitMQ, Redis, and application ports off the public firewall. Docker-published ports may bypass host firewall rules, so use the cloud firewall as the outer boundary.

Point two DNS A records, such as `app.example.com` and `api.example.com`, to the Droplet. Do not create an AAAA record unless IPv6 reaches the same host. Install Docker Engine and Compose following the official Ubuntu instructions, then clone this repository onto the host. Copy [the single-host example](staging.singlehost.env.example) to ignored `staging.env`, fill every placeholder and secret, and restrict that file to the operator. Do not send credentials in chat or commit them. For the initial infrastructure smoke, keep `LLM_PROVIDER=mock`; step 2 replaces it with a real provider.

Use the base Compose file, which runs PostgreSQL, RabbitMQ, Redis, backend, and frontend with persistent service volumes, plus the [HTTPS overlay](docker-compose.staging.https.yml):

```sh
docker compose --env-file staging.env -f docker-compose.yml -f docker-compose.staging.https.yml config --quiet
docker compose --env-file staging.env -f docker-compose.yml -f docker-compose.staging.https.yml up -d --build
docker compose --env-file staging.env -f docker-compose.yml -f docker-compose.staging.https.yml ps
```

Check the frontend and API over HTTPS as described below. The base file binds the database, broker, Redis, and app ports to `127.0.0.1` on the host; Caddy alone publishes 80/443. PostgreSQL and RabbitMQ have named volumes; Redis is transient, with durable run state in PostgreSQL. Volumes survive a container restart but do not replace backups. A single-host outage affects all services; test database backup and restore before relying on this pilot for retained data.

## Staging with external private services

The repository provides [a Caddy overlay](docker-compose.staging.https.yml) for the [staging Compose file](docker-compose.staging.yml). It serves the frontend and API on two hostnames under the same site. Only ports 80 and 443 are public; Compose binds frontend port 3000 and backend port 8085 to host loopback. PostgreSQL, RabbitMQ, and Redis are external private services. The Caddy volume retains TLS certificates across container restarts.

1. Point both staging DNS names to the host. Allow inbound TCP 80 and 443 and outbound access for certificate issuance and the private services. Install Docker with Compose. Do not point a production domain at this pilot before the owner approves it.
2. Copy `staging.env.example` to ignored `staging.env` on the host. Set `STAGING_APP_DOMAIN` and `STAGING_API_DOMAIN` to bare DNS names. Set `AUTH_ALLOWED_ORIGINS=https://<app-domain>` and `VITE_API_ORIGIN=https://<api-domain>` exactly; both names must be on the same site. Supply private service endpoints, account hashes, and provider configuration through the host's secret store or a restricted `staging.env`. Never commit or print its contents.
3. Validate and deploy from the repository root:

   ```sh
   docker compose --env-file staging.env -f docker-compose.staging.yml -f docker-compose.staging.https.yml config --quiet
   docker compose --env-file staging.env -f docker-compose.staging.yml -f docker-compose.staging.https.yml up -d --build
   docker compose --env-file staging.env -f docker-compose.staging.yml -f docker-compose.staging.https.yml ps
   ```

4. Verify the frontend at `https://<app-domain>`, the API at `https://<api-domain>/api/auth/csrf`, and a 404 at `https://<api-domain>/actuator/health/readiness`. From the host, check `http://127.0.0.1:8085/actuator/health/readiness` for 200. Sign in and verify a browser request to the API carries the session cookie. Record the observed certificate, deployed commit, and service health in [the acceptance record](SPRINT6_ACCEPTANCE.md).

The example selects `LLM_PROVIDER=mock` only for this infrastructure smoke. Its research output is synthetic and labelled. Do not use a research run from this configuration as real-provider acceptance. In step 2, set a real provider and search credential, rebuild/restart, and test a new run.

Caddy obtains and renews public certificates when DNS resolves to the host and ports 80/443 are reachable. If the host already has an HTTPS proxy, use the base Compose file and route these same hostnames to loopback ports 3000 and 8085 instead of running the overlay. Keep `/actuator/*` off the public API route.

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
