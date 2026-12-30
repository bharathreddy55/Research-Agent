# ResearchAgent

[![ResearchAgent checks](https://github.com/bharathreddy55/Research-Agent/actions/workflows/ci.yml/badge.svg)](https://github.com/bharathreddy55/Research-Agent/actions/workflows/ci.yml)

ResearchAgent turns a question into a report with citations and a PDF. Readers can trace a claim back to the text used to support it. The seven-stage workflow records progress and retains report revisions.

**Try the evidence review** · Open the [portfolio preview](https://bharath-reddy-mu.vercel.app/#researchagent) and select **Preview**. Compare a claim with the saved excerpt before revealing the reviewer’s decision. This uses synthetic examples. It does not run a live model.

[Sample review PDF](https://github.com/bharathreddy55/bharathreddy55/blob/main/examples/evidence-example.pdf) · [Evaluation cases](evaluation/v1/) · [Local setup](#local-setup) · [Operations](OPERATIONS_RUNBOOK.md) · [Acceptance record](SPRINT6_ACCEPTANCE.md)

## Verify the project

Use Java 21, Maven 3.9+ and Node.js 24. From the repository root:

```sh
mvn -B -ntp verify
cd frontend
npm ci
npm run lint
npm run build
```

[GitHub Actions run 52699099710](https://github.com/bharathreddy55/Research-Agent/actions/runs/52699099710) passed 177 Java tests with no skips, plus frontend lint and build. The synthetic evaluation matched 6 quotations, accepted 5 citation structures and matched 2 reviewer selections across 7 cases.

For the evidence checks alone, run `mvn -Dtest=SavedFixtureEvaluationTest test` from the root. The [seven synthetic cases](evaluation/v1/README.md) include deliberate errors. A quotation can be copied correctly while its interpretation is unsupported. The checks do not measure real-world accuracy.

## Data and API

The [initial schema](src/main/resources/db/migration/V1__initial_schema.sql) defines runs, queued work, sources, claims, steps and reports. Later [Flyway migrations](src/main/resources/db/migration/) add report revisions, ordered progress and admission indexing. Start with [session setup](#local-sign-in-and-private-runs) before calling `/api/runs`.

## 🏛️ System Architecture

```mermaid
graph TD
    User([User / Browser]) <-->|React 19 Dashboard| Frontend[Nginx / Vite UI]
    User <-->|HTTP / SSE Stream| API[Spring Boot 3 REST API]
    API -->|Commit run + outbox intent| Postgres[(PostgreSQL DB)]
    Postgres -->|Claim committed intent| Dispatcher[Outbox Dispatcher]
    Dispatcher -->|Confirmed persistent message| RabbitMQ[(RabbitMQ Queue)]
    RabbitMQ -->|Consume Job| Worker[Async Agent Worker]
    Worker <-->|7-Agent Loop| Orchestrator[Research Orchestrator]
    Orchestrator <-->|LLM API| Gemini[Gemini / OpenAI]
    Orchestrator <-->|Web Search| Search[Tavily API / Fallback]
    Orchestrator <-->|SSRF Guard| SafeReader[SafeWebReader Jsoup]
    Worker -->|Persist Runs/Steps| Postgres
    Worker -->|Commit ordered progress| Postgres
    Worker -->|Signal new event| Redis[(Redis Pub/Sub)]
    Redis -->|Wake stream| API
    API -->|Replay committed events| Postgres
```

---

### Durable job publication

Creating a run commits its database row and a `research_job_outbox` intent in one transaction. A scheduled dispatcher claims committed intents, publishes persistent messages, and marks them sent only after RabbitMQ confirms delivery and does not return the message as unroutable. Failed attempts remain in the outbox with backoff; expired publication claims can be reclaimed after a restart. The RabbitMQ message ID is the run ID, and the worker's locked run-status transition prevents duplicate messages from starting an already claimed or completed run.

Set `OUTBOX_POLL_MS` to change the dispatcher interval (default 2000 ms). Outbox rows remain in the database after delivery for audit. This provides recoverable, at-least-once publication; a crash after broker acceptance and before marking the row sent can produce a duplicate message. Offline tests cover rollback, commit visibility, retry, expired-claim recovery, routing/confirmation failure, and duplicate worker claims. PostgreSQL and live RabbitMQ behavior still need deployment verification.

### Durable progress replay

Each progress event commits to `run_progress_events` with a sequence allocated under the run row lock. Redis signals SSE servers to fetch committed events; periodic database reads also recover missed signals. `GET /api/runs/{id}/stream?after=N` checks run ownership and validates the cursor, then replays later events in order. The browser carries its last sequence across reconnects and ignores duplicate delivery. The stream emits `GAP` if saved history has a missing sequence and checks ownership on every replay read. Finished-run events expire after seven days; active-run events remain. For existing databases, follow the [Flyway upgrade instructions](#existing-database-migration-and-staging) before deploying. Browser fault and hosted multi-instance behavior still require acceptance checks.

### Worker ownership and recovery

When a worker claims a queued run, it records a worker ID, a unique attempt ID, and a 60-second lease. A separate thread renews the lease every 10 seconds, including while a provider call blocks the pipeline thread. Startup and periodic recovery fail only runs with an expired owned lease. Final results and worker failure writes require the matching attempt ID and an active lease, so a stale worker cannot overwrite a run that recovery has closed. Cancellation remains terminal; the same attempt can still save usage from an already-started call.

Set `WORKER_RECOVERY_POLL_MS` to change the recovery scan interval (default 15000 ms). An expired run is marked `FAILED`; it is not resumed from a partial step. Existing active rows created before worker leases were added have no attempt ID and are left untouched. After stopping all old-version workers during deployment, review and resolve those legacy rows manually. Live multi-instance PostgreSQL and RabbitMQ behavior still needs verification.

---

## 🤖 The 7-Agent Loop

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant P as 1. Planner Agent
    participant S as 2. Searcher Agent
    participant R as 3. Reader Agent
    participant V as 4. Verifier Agent
    participant W as 5. Writer Agent
    participant C as 6. Reflection Critic
    participant CV as 7. Citation Validator

    User->>P: Decompose Query
    P-->>S: 3–5 Sub-Questions & Search Queries
    S-->>R: Top Ranked URLs (Filtered)
    R-->>V: Raw Web Content & Extracted Claims
    V-->>W: Candidate claims, source groups & uncertainty
    W-->>C: Initial Draft Report
    C-->>CV: Refined Draft (Max 1 Revision Pass)
    CV-->>User: Audited Cited Brief & PDF Report
```

---

## 🛡️ Security & Cost Guardrails Matrix

| Guardrail | Enforcement Level | Implementation |
|---|---|---|
| **Authentication and ownership** | API and Service | Configured local accounts with BCrypt hashes and session cookies. All run routes require sign-in and check the owner; listing returns only the current user's runs. |
| **PDF resource isolation** | PDF Renderer | Report markup is sanitized; all external resource loading is denied before and after URI resolution, including HTTP, local files, fonts, stylesheets, and images. |
| **SSRF connection-time DNS validation** | Network Layer | `SafeWebReader` checks every resolved address in the HTTP connection manager before connecting, including on redirects. It rejects loopback, private, link-local, metadata, and IPv6 ULA destinations, as well as URLs containing credentials. |
| **Redirect Bypass Protection** | HTTP Client | `SafeWebReader` follows at most three redirects manually. Each hop undergoes URL validation and connection-time address validation. |
| **Prompt Injection Defense** | LLM Context | `ReaderAgent`: Wraps untrusted crawled HTML inside `<untrusted_web_content>` XML blocks with explicit system prompt boundary rules. |
| **Mid-Run Cost Cap** | Token Tracker | `CostTracker`: Model pricing table in paise (1 INR = 100 paise). Immediately aborts LLM loop if run cost exceeds target budget (default ₹15). |
| **Global Daily Spend Cap** | Service Level | `DailySpendCapService`: Rejects new runs if cumulative daily spend exceeds configured threshold (default ₹500 / 50,000 paise). |
| **Evidence rendering** | Post-Processing | `CitationValidator` renders source quotations and citations from saved snapshots. It checks quotation origin, not factual support. The older citation sanitizer remains a structural compatibility helper. |

---

## Research evaluation status

The old 10-question table used mock model output and did not include saved source snapshots or human evidence labels. Its percentages are withdrawn; they do not measure research accuracy. The legacy benchmark test has been removed. A versioned, reproducible [saved-fixture evaluation](evaluation/v1/README.md) exercises quotation provenance, citation structure, selection, and uncertainty wording on seven synthetic cases. These hand-authored cases do not measure real-provider accuracy. Reviewed live runs are still required before publishing an accuracy figure.

---

## Local setup

### Prerequisites
- **Java 21 LTS**
- **Maven 3.9+**
- **Node.js 24** (for frontend)
- **Docker & Docker Compose**

### 1. Launch with Docker Compose (Recommended)
```bash
# Clone repository
git clone https://github.com/bharathreddy55/Research-Agent.git
cd Research-Agent

# Configure local DB, RabbitMQ, Redis credentials, accounts, and API keys in .env
cp .env.example .env

# Start full stack (PostgreSQL, RabbitMQ, Redis, Backend, Frontend)
docker compose up -d --build
```
Access the web dashboard at `http://localhost:3000` and REST API at `http://localhost:8085/api/runs`.

Set nonempty `DB_USER`, `DB_PASS`, `RABBITMQ_USER`, `RABBITMQ_PASS`, and `REDIS_PASSWORD` in `.env`. Keep that file out of Git. On a new PostgreSQL database, Flyway applies `V1` through `V4` automatically; Hibernate validates the result. If the PostgreSQL volume already contains data, its stored role password must match `DB_PASS` because changing the environment value does not change an existing database role.

### Existing database migration and staging

The canonical versioned migrations live in [`src/main/resources/db/migration`](src/main/resources/db/migration). `V1` creates a new schema, `V2` adds report revisions, `V3` adds progress replay, and `V4` adds the active-run admission index. Hibernate no longer changes the schema at startup (`ddl-auto: validate`). The older [`007`](scripts/migrations/007_report_revisions.sql) and [`008`](scripts/migrations/008_run_progress_events.sql) scripts document those same two changes for installations that applied them manually.

For a database created by an older Hibernate version, first take a backup and test its restore into staging. Check that its tables and columns match the pre-`V2` schema, resolve any duplicate `(run_id, version)` report rows, and remove or repair progress events whose run no longer exists. Set `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true` for **one reviewed startup** to mark the existing schema as version 1; Flyway then applies `V2` through `V4`. Set it back to `false` for subsequent starts. If `V2` or `V3` was already applied manually, its idempotent statements preserve those changes. A schema that differs from the expected baseline must be reconciled before running this path; Hibernate validation will stop startup if required columns are missing.

[`docker-compose.staging.yml`](docker-compose.staging.yml) runs the backend and frontend against external PostgreSQL, RabbitMQ, and Redis. Supply its required environment variables through the host's secret store; use a JDBC PostgreSQL URL with SSL enabled, configure broker/Redis TLS according to those hosts, and set `VITE_API_ORIGIN` to the public HTTPS API origin **at frontend build time**. Set `AUTH_ALLOWED_ORIGINS` to the exact HTTPS frontend origin. The containers bind only to loopback. The optional [Caddy overlay](docker-compose.staging.https.yml) exposes same-site frontend and API domains on HTTPS and retains certificates in a volume. Browser session state remains in one backend instance, so keep a single backend or add sticky/shared sessions before scaling it. No hosted service or staging domain is configured in this repository.

For a temporary staging host, copy [`staging.env.example`](staging.env.example) to ignored `staging.env`, replace every placeholder, and run `docker compose --env-file staging.env -f docker-compose.staging.yml -f docker-compose.staging.https.yml config --quiet` before `docker compose --env-file staging.env -f docker-compose.staging.yml -f docker-compose.staging.https.yml up -d --build`. A secret store or restricted file should provide the real values. This starts Caddy, which requests TLS certificates when the DNS names and ports 80/443 are ready; it does not create PostgreSQL, RabbitMQ, Redis, DNS, or a hosting server. See [the staging runbook](OPERATIONS_RUNBOOK.md) for checks and the existing-proxy alternative.

For the first single-host private pilot, use [`staging.singlehost.env.example`](staging.singlehost.env.example) and combine [`docker-compose.yml`](docker-compose.yml) with the same HTTPS overlay. This starts PostgreSQL, RabbitMQ, and Redis privately on the host as well as the backend and frontend. The [runbook](OPERATIONS_RUNBOOK.md) gives the exact command and required host setup; this arrangement still needs a real server, DNS, and tested backups.

The selected ₹0 pilot route uses an Oracle Always Free Arm VM and one free DNS hostname. See [the zero-cost staging plan](ZERO_COST_STAGING_PLAN.md), [`staging.oracle.env.example`](staging.oracle.env.example), and the [single-origin HTTPS overlay](docker-compose.staging.free.yml). The VM, DNS, free-tier provider access, and real-provider acceptance are not yet in place.

## LLM failures and explicit demo mode

Select `LLM_PROVIDER=gemini` or `LLM_PROVIDER=openai` and configure that provider's API key. Missing or placeholder credentials and unknown providers stop startup with a configuration error. A failed model request stops the research run with `FAILED`; it never substitutes sample findings or quotations. Provider error details are preserved internally as the exception cause.

For an intentional demo, select `LLM_PROVIDER=mock` (the `local` profile also selects this provider). Demo reports display **DEMO MODE — SYNTHETIC OUTPUT**, generate no factual claims or quotations, and record zero model tokens and model cost. Real API keys are ignored in mock mode. Search and page fetching are separate services and may still access the web in a demo run.

### Search outcomes

Tavily is the primary search provider. When it has no results or is unavailable, the app can try DuckDuckGo HTML; set `SEARCH_ALLOW_SECONDARY_FALLBACK=false` to disable that second attempt. Search traces show each provider's `SUCCESS`, `EMPTY`, or `UNAVAILABLE` outcome and a short diagnostic. The HTML provider accepts only links present in its response and does not invent a Wikipedia result or a relevance score.

If both providers find no results, the run has no candidate sources. If search is unavailable and no source was discovered, the run fails with an explicit search error. When another provider finds sources after an outage, the resulting report is marked **Partial search coverage**. These statuses describe search availability; they do not establish that a discovered page was successfully fetched or that it supports a claim.

### Quotation evidence

ReaderAgent accepts a claim only when its quotation matches the fetched, extracted page text. `literal-whitespace-v1` first tries a literal match, then permits only whitespace folding (including nonbreaking spaces). It trims outer whitespace and preserves case, punctuation, numbers, units, and negation. Word fragments and partial decimal values are rejected. This establishes text provenance; semantic support, source independence, and report citation accuracy remain separate checks.

Accepted claims retain the unmodified source passage, submitted model quotation, requested source URL, snapshot UUID, SHA-256 hash of UTF-8 extracted text, match status, normalization version, and half-open UTF-16 character offsets. Source text/identity fields cannot be overwritten by normal ORM updates. Full quotations are saved without truncation. The Claims tab can highlight the passage in the saved snapshot even after the live page changes. These snapshots contain extracted text rather than archived HTML. Rejected extractions are excluded from claims and recorded as counts/reasons with bounded examples in the reader trace.

Older claims remain readable with validation unavailable; run research again to create checked evidence. No historical validation is inferred. The versioned database migrations now supply these columns on a new PostgreSQL installation. Regression tests use simulated model outputs and H2; existing-data migration and browser appearance require separate staging acceptance checks.

### Source independence and candidate corroboration

`source-families-v1` groups fetched snapshots by registrable domain, configured publisher group, normalized identical text, or substantial text overlap. It uses Guava's bundled Public Suffix List data, including private suffixes, rather than splitting hostnames at the last two labels. See [Guava's domain-boundary documentation](https://guava.dev/releases/snapshot/api/docs/com/google/common/net/InternetDomainName.html) and the [Public Suffix List explanation](https://publicsuffix.org/learn/). The pinned Guava dependency must be updated to refresh that bundled list; unknown suffixes remain explicitly unknown.

The policy records the final fetched URL/hostname, registrable domain, optional publisher group, source family ID, and policy version. Near-copy detection uses normalized five-word shingles: at least 20 distinct shingles and at least 85% overlap relative to the smaller set. This is a conservative heuristic that can miss rewritten syndication or group independently written texts. Long repeated quotations (at least 20 words) also collapse candidate support groups. Family membership can be transitive; model-proposed claim support links remain direct and are never merged transitively.

Optionally set `EVIDENCE_PUBLISHER_GROUPS_JSON` to an operator-maintained JSON map, e.g. `{"example.org":"publisher-a","example.net":"publisher-a"}`. Keys must be canonical registrable domains and values nonempty group IDs up to 128 characters. Entries group related publishers; different IDs do **not** certify independence. The default is an empty map. Ownership data is never inferred from a model response.

Verifier links must reference real, quote-grounded claims from validated snapshots. Malformed fields, out-of-range/self links, missing provenance, and conflicting support links are rejected or excluded. Candidate hosts and evidence-group counts remain inspectable in the Claims tab; proposed contradictions are retained. Multiple candidate groups remain `UNVERIFIED` with `INDEPENDENCE_UNCONFIRMED`: distinct sites/text alone cannot establish separate editorial ownership or separate underlying research. Automatic promotion to `VERIFIED` is disabled until a separate trustworthy support/independence assessment exists. Unverified findings remain available to the writer with those limits.

The web API now returns `evidenceAssessment` for reports (`QUOTATION_ORIGIN_ONLY` or `LEGACY_UNASSESSED`) and `assessmentStatus` for claims (`QUOTATION_ORIGIN_ONLY`, `LEGACY_UNASSESSED`, or `POSSIBLE_CONFLICT`). Historical `confidenceScore`, claim counts, and raw claim `status` stay in the database for compatibility but are not emitted as factual-quality verdicts by these endpoints. The dashboard and PDF display the assessment text instead of a “% Verified” badge. Older saved reports are labelled unassessed because their original evidence checks cannot be inferred after the fact.

Use the versioned Flyway migrations when upgrading the database. Historical rows have no inferred independence assessment. Backend compilation and frontend production build are checked separately from regression, browser, provider, and deployment acceptance.

### Report citations and claim support

The writer and revision writer return structured selections of existing claim IDs. The application revalidates each claim against its run, source number, saved snapshot UUID and hash, URL, quote span, and matcher version. It then renders the source quotation and bibliography itself; the model cannot invent the report's prose, source number, title, or link. The report stores its selection and evidence manifest.

Candidate claim statements appear only as **unassessed interpretations**, explicitly separated from the cited quotation. A quotation match proves where the text occurred, not that it entails the statement, that the source is reliable, or that the finding is scientifically true. Proposed contradictions are labelled as proposals. The legacy citation sanitizer remains only a structural helper and its trace explicitly says it did not assess support. Report text therefore exposes evidence origins without claiming semantic validation.

## Local sign-in and private runs


The web server requires `AUTH_USERS_JSON`, a JSON object mapping stable lowercase usernames (letters, numbers, `.`, `_`, `-`, up to 64 characters) to BCrypt password hashes with cost 10–16. There are no built-in credentials, public registration, or password reset endpoints. Account provisioning is an administrator operation; restart the server after changing accounts. Authentication accounts are required only in server mode; CLI mode remains available.

To generate a hash on Windows, run these commands from the project folder in an interactive PowerShell terminal. The password prompt hides input and prints only its hash:

```powershell
mvn -DskipTests compile
./scripts/hash-password.ps1
```

Paste the generated hash into `.env` for Docker Compose, preserving the single quotes around the JSON so dollar signs are not expanded. Replace the placeholder below with the actual hash:

```dotenv
AUTH_USERS_JSON='{"alice":"PASTE_BCRYPT_HASH_HERE"}'
AUTH_ALLOWED_ORIGINS=http://localhost:3000,http://localhost:5173
AUTH_COOKIE_SECURE=false
```

For multiple users, add more username/hash entries. For direct Maven/Java server launches, `.env` is not automatically loaded; set the environment variable in the launching terminal instead:

```powershell
$env:AUTH_USERS_JSON = '{"alice":"PASTE_BCRYPT_HASH_HERE"}'
```

Open the dashboard and sign in. Sessions use an HttpOnly cookie, expire after 30 minutes of inactivity, and are invalidated on sign-out. Existing live streams close when the session is invalidated or a new sign-in changes its identity. Creation and cancellation require a session CSRF token; the UI obtains it automatically. Live events and PDF downloads use the same session. `X-User-Id` is ignored. Other users' run IDs return 404, and history contains only the signed-in user's runs. Existing runs without a matching authenticated username remain inaccessible; any reassignment must be performed explicitly by the administrator, not inferred from client headers.

For API clients, first GET `/api/auth/csrf` while retaining cookies, POST URL-encoded `username` and `password` to `/api/auth/login` with the returned token in its `headerName`, then GET `/api/auth/csrf` again because login rotates the session/token. Send the cookie on all subsequent API requests and the current CSRF header on POST requests. POST `/api/auth/logout` with that header to sign out. Unauthenticated reads return 401; missing/invalid CSRF tokens return 403.

Set `AUTH_ALLOWED_ORIGINS` to the exact frontend origins you serve. Use HTTPS and `AUTH_COOKIE_SECURE=true` when deploying. Host the dashboard and API on the same site for SameSite=Lax cookies; a different-site deployment requires a separate cookie policy. The default browser API origin is `http://localhost:8085`; set `VITE_API_ORIGIN` in `frontend/.env.local` before a local build to change it. Sessions currently live in one backend instance's memory: restarting requires sign-in again, and multiple instances need sticky sessions or a shared session store.

PDFs preserve headings, lists, tables, code, and HTTP/HTTPS citation links. Report images, embedded media, and user-supplied styles are removed; the renderer cannot load remote or local resources. Citation links remain clickable and are not fetched during rendering.
PDF export accepts at most 500,000 Markdown characters and a 2,000-character title. At most two exports render at once per backend process; further requests receive a retryable 503. Oversized saved reports remain available as Markdown and receive a 413 on PDF export.
Unchanged saved revisions reuse a small in-memory PDF cache. The cache holds at most eight PDFs and 16 MiB per backend process; each PDF must be at most 4 MiB to be cached. Restarting the backend clears it.

Report revisions are saved as separate rows. When reflection revises a draft, both the original evidence-rendered draft and final report commit with the completed run. `GET /api/runs/{id}/report` returns the latest; add `?version=2` to retrieve a specific revision. The same option works on `GET /api/runs/{id}/pdf`. Both routes check run ownership. `previousDraftContent` contains the immediately preceding stored revision when one exists. Flyway applies the report-revision migration during startup. Older drafts that were overwritten before this fix cannot be reconstructed, so a legacy v2 row may have no v1 to retrieve.

For a single-instance private pilot, use the [operations runbook](OPERATIONS_RUNBOOK.md) to prepare backups, restore checks, alert routing, and rollback. The API provides public liveness and readiness probes at `/actuator/health/liveness` and `/actuator/health/readiness`; other Actuator paths are denied. Readiness includes PostgreSQL, RabbitMQ, and Redis. The app emits named log signals for overdue outbox work and recent failed runs. These signals require a hosting-platform alert destination to notify an operator. Active-run admission now fails closed when the database count cannot be read; simultaneous requests can still race at the configured limit.

## Cancelling research

Use **Cancel research** to persist a cancellation request. A queued cancelled job is skipped by workers. Active workers check the shared database status before model calls, search requests, page reads, and redirects, and periodically during active page reads. Cancellation also blocks a second reflection/revision call. The synchronous model SDKs are configured for one attempt so their retry loops cannot start further attempts after cancellation.

Cancellation is cooperative: a request already sent to a provider may finish or time out and may still be billed. Returned token usage is retained, including usage from a call that finished after cancellation. If a failed provider request supplies no usage, the application cannot determine its final bill from that response. Refresh run details after the worker returns to see the latest recorded usage.

Cancellation and final result persistence lock the same database row. If cancellation wins, later worker results cannot change the run to COMPLETED or FAILED and no final database report is saved. If completion commits first, a later cancel request returns the completed run. Worker terminal events are published after result persistence commits, so a completion event refers to an available report. Cancelled jobs are acknowledged without repeating research.

## 📄 License
MIT License — free for educational and commercial development.
