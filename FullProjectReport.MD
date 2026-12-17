# ResearchAgent: full project explanation

**A plain-language guide to what we are building, how a research request travels through the system, and what a developer must connect before launch.**

**Project snapshot:** 28 October 2026. This describes the code in the current workspace. Some recent changes are still local and may not yet be in a deployed version.

## 1. The idea in one minute

ResearchAgent is a website where a person enters a research question and receives a cited brief. The person can watch progress, open the finished report, inspect the sources and the system's working notes, and download a PDF.

Behind the website is a Java application that coordinates seven specialist steps. Some steps ask an AI model for a plan or a selection of evidence; other steps search and read websites or check the saved evidence. These are **software roles**, not seven human researchers. The goal is to make the report traceable to source material. A citation shows where text came from; it does **not** by itself prove that a source is reliable or that an interpretation is true.

The simplest mental picture is:

> **Website = front desk. Java backend = manager. RabbitMQ = work queue. Worker and seven steps = research team. PostgreSQL = filing cabinet. Redis = live progress channel.**

## 2. What a person sees

1. **Sign in.** An administrator has already created their account. The site does not yet offer public sign-up or password reset.
2. **Enter a question.** For example: “What evidence exists for a new battery technology?” Choose Quick, Standard, or Deep. The current form also has a spending limit control.
3. **Start the research.** The page shows the new task and progress messages. The task can be cancelled while it is active.
4. **Read the result.** A completed task has a research brief, a source list, claim/evidence details, and a step trace. The person can download a PDF and revisit past tasks.

If the system cannot reach a model or search provider, the task should show a failure or limited coverage rather than quietly inventing a source. In deliberate demo mode, synthetic output is labelled as such.

## 3. One request, from start to finish

Imagine that a signed-in user asks: **“What is known about solid-state batteries?”**

| Stage | What happens in ordinary language | Main component |
| --- | --- | --- |
| 1. Receive | The website sends the question to the backend. The backend checks who is signed in and records a new task under that person's account. | React website and Spring Boot API |
| 2. Queue | The backend records a durable “work to send” note in PostgreSQL, then a dispatcher sends the job to RabbitMQ. The user does not have to keep the page open for the job to exist. | PostgreSQL outbox and RabbitMQ |
| 3. Work | A worker claims the job. It holds a time-limited lease so a second worker does not silently take over healthy work. | Java worker |
| 4. Plan | The planner breaks the question into smaller questions and search terms. | Planner |
| 5. Find and read | The searcher finds candidate pages. The reader fetches allowed public pages, extracts text, and asks the model to identify candidate claims with quotations. | Searcher and Reader |
| 6. Check evidence | The system checks that a quotation really appears in the saved page text. It groups related or copied sources, records uncertainty, and avoids treating different website names as proof of independence. | Evidence checks and Verifier |
| 7. Draft and review | The writer selects saved claim IDs. Application code renders the quoted passages and citations. A critic can request one revision. | Writer, Reflection Critic, Citation Validator |
| 8. Save and show | The backend saves the final status, report versions, sources, claims, and trace in PostgreSQL. Progress is sent through Redis to the open page. The page fetches the report; PDF is generated when requested. | PostgreSQL, Redis, API, PDF renderer |

The backend also supports cancellation. A call already sent to an outside provider might finish and incur usage before the worker notices cancellation. A cancelled task cannot later be marked completed by a stale worker. If a worker disappears, an expired lease marks the task failed; the current system does not resume halfway through the seven steps.

## 4. What the seven roles actually do

| Role | Everyday analogy | Important limit |
| --- | --- | --- |
| Planner | Makes the research checklist. | A good plan does not guarantee good sources. |
| Searcher | Finds candidate books and articles. | A search result is a lead, not evidence yet. |
| Reader | Opens pages and copies relevant passages. | A copied passage can still be misleading or wrong. |
| Verifier | Compares claims and records possible support or conflict. | Separate sites may share one publisher or underlying study. True independence is not yet established automatically. |
| Writer | Chooses which saved claims belong in the brief. | The model selects claim IDs; it does not get to invent report citations or factual prose. |
| Reflection Critic | Checks whether the draft covers the question and may request one revision. | It is an AI review, not a human fact check. |
| Citation Validator | Builds the cited report from the stored evidence. | A correct citation proves provenance of a quotation, not the truth of every interpretation. |

The initial draft and revised final report now have separate saved versions when a revision occurs. The default view opens the latest version. The API can retrieve a particular version and make a PDF of that version. Earlier versions that were overwritten before this fix cannot be recovered from the current database rows.

## 5. How the pieces talk to one another

```text
Person's browser
    |
    | asks questions, signs in, reads reports
    v
React website (frontend)
    |
    | HTTPS requests and a session cookie
    v
Spring Boot Java API (backend) ---- PostgreSQL (saved tasks and evidence)
    |                                    |
    | durable job intent                 | dispatcher reads the intent
    +------------------------------------+
                                         v
                                     RabbitMQ (job queue)
                                         |
                                         v
                                  Java research worker
                                   |              |
                              AI/search APIs   Redis (live progress)
                                                  |
                                                  v
                                         Browser progress stream
```

**Frontend to backend:** The website already calls the Java API. Locally, its default API address is `http://localhost:8085`. The website served by Docker Compose is at `http://localhost:3000`. The frontend Docker build now accepts `VITE_API_ORIGIN` as a build argument. For a real website, the developer supplies the HTTPS backend address at build time, serves both through HTTPS, and allows the exact frontend origin in `AUTH_ALLOWED_ORIGINS`. Login uses a browser session cookie, so domain and cookie settings must be designed together.

**Backend to database:** Only the Java backend connects to PostgreSQL. The browser does not connect directly to the database. The backend stores tasks, sources, saved extracted page text, claims, traces, report versions, and queue intent. Flyway now applies versioned migrations and Hibernate validates the resulting schema. An existing database needs a reviewed baseline and tested backup restore before this change is deployed.

**Queue and live updates:** RabbitMQ holds research jobs for the worker. PostgreSQL now saves ordered progress events for each run. Redis tells open browser streams when to read those committed events; the browser also checks the database through the API after reconnecting. These services have different jobs. Progress events for finished runs are retained for seven days, while active-run events remain until the run finishes. If older history has expired, the page shows a gap and refreshes the saved run state and step trace. Existing PostgreSQL installations need migration `008_run_progress_events.sql` before deploying this change.

## 6. The developer's connection checklist

| Connection or decision | What the developer must do | Current state |
| --- | --- | --- |
| PostgreSQL database | Choose local PostgreSQL or a managed PostgreSQL host, provide host, port, database name, username, password, SSL settings, and a reachable network path. Back up data and manage schema changes. | Docker Compose includes local PostgreSQL. No Supabase project is connected. |
| RabbitMQ | Run a broker, provide its address and credentials, and confirm messages reach the worker. | Docker Compose includes a local broker. |
| Redis | Run Redis and point the backend at it for progress streaming. | Docker Compose includes local Redis. |
| AI model | Choose Gemini or OpenAI and set the matching API key and model. `mock` is only for a labelled demo. | Provider integration exists; real credentials are supplied by the operator. |
| Web search | Set a Tavily key for the primary search service. A secondary HTML search can be enabled. | Integration exists; external access and results need live checks. |
| Login accounts | Generate BCrypt password hashes and place the username/hash map in `AUTH_USERS_JSON`. Plan account creation, password reset, and session storage before a public launch. | Local admin-provisioned accounts and session login exist. Supabase Auth is not integrated. |
| Website to API | Set `VITE_API_ORIGIN` at frontend build time, `AUTH_ALLOWED_ORIGINS` in the backend, HTTPS, and cookie settings for the chosen domains. | Local addresses are wired. Production domains are not. |
| Deployment | Host the frontend, backend/worker, database, RabbitMQ, and Redis. Add secrets, health checks, logs, backup/restore, and operational monitoring. | Local Docker Compose exists; live deployment remains a separate task. |

### If the developer chooses Supabase for PostgreSQL

Supabase would provide the **PostgreSQL database**, not this project's research worker, queue, Redis stream, or login system. No Supabase project, URL, password, or Auth integration is present in this repository.

1. The project owner creates a Supabase project and gives the developer a secure way to use its database connection details. Do not put the password in frontend code or Git.
2. The developer copies the **JDBC** connection settings from Supabase's **Connect** panel. A long-running Java backend can use a direct connection when its host has IPv6, or the session pooler when it needs IPv4. The session pooler uses the host and username shown by Supabase. Enable SSL. [Supabase's Spring Boot guide](https://supabase.com/docs/guides/getting-started/quickstarts/spring-boot) and [connection guide](https://supabase.com/docs/guides/database/connecting-to-postgres) explain the current options.
3. Set the backend's `SPRING_DATASOURCE_URL` to a JDBC URL such as `jdbc:postgresql://<host-from-connect>:5432/<database>?sslmode=require`, and provide matching `DB_USER` and `DB_PASS` securely. These are placeholders; copy the real host, database, port, and username from Supabase. The staging Compose file accepts an external database URL; local Compose also accepts an override but still starts its local PostgreSQL service.
4. Decide where the tables live. Current code defaults to PostgreSQL's `public` schema. Supabase recommends a separate application schema because `public` may be exposed through its Data API. Moving schemas requires deliberate changes to Hibernate configuration and migration SQL; it is not already done here. [Supabase's Spring Boot guide](https://supabase.com/docs/guides/getting-started/quickstarts/spring-boot) describes that choice.
5. On a fresh database, Flyway applies the versioned schema migrations automatically. For a pre-Flyway database, back it up, test a restore, review the existing schema, and use the one-time baseline procedure in [README](README.md) before Flyway applies report-revision and progress-event changes. Never put database credentials in frontend code or Git.
6. Verify a real end-to-end run against the chosen database and broker, including sign-in, job dispatch, progress, cancellation, source storage, report retrieval, and PDF download. Offline tests alone do not establish that the hosted services are connected correctly.

Supabase **Auth** is a separate product and is not used by this application. Connecting the database does not automatically connect sign-in. Replacing the current account system with Supabase Auth would be a new development task.

## 7. What is already built, and what still needs work

**Built in the current workspace:** the React dashboard, Java API, local sign-in, owner-specific task access, queue dispatch, worker lease and cancellation handling, seven research stages, saved evidence, report versions, and PDF generation. Docker Compose can start local PostgreSQL, RabbitMQ, Redis, backend, and frontend once valid credentials are supplied.

**Still open before claiming a reliable public service:**

- Live progress now replays committed, ordered PostgreSQL events after a disconnect. Redis signals new events, and periodic database reads cover missed signals. Browser fault testing and hosted multi-instance verification remain to be done.
- The dashboard, API, and PDF now label current reports as quotation-origin checked and older reports as unassessed. This still does not prove source independence, semantic support, or factual truth; those assessments remain future work.
- The older README's unsupported benchmark percentages have been withdrawn. A reproducible synthetic-fixture evaluation now checks selected evidence paths, but no reviewed live-provider dataset exists yet. Real-world research accuracy remains unmeasured.
- Live multi-instance PostgreSQL/RabbitMQ behavior, browser behavior, hosted provider access, and deployment recovery still need acceptance checks.
- The local account store lacks public sign-up and password reset. Sessions live in one backend instance's memory.
- Existing PostgreSQL installations need the report revision migration. Previously overwritten drafts are unrecoverable without backups.

This distinction matters for the non-technical owner: **a working local prototype and a trustworthy public product are different milestones**. The remaining work is mainly connection, deployment, user experience during failures, and evidence-quality validation.

## 8. What the project owner needs to decide or supply

The developer can write connection code and deployment configuration, but the owner must choose where the service will live and provide access to the relevant accounts:

1. **Hosting:** where will the website and long-running Java backend run, and what domain names will they use?
2. **Database:** local/managed PostgreSQL or Supabase; if Supabase, create the project and grant secure database access.
3. **External services:** which AI provider and search provider accounts/keys will be used? Who operates RabbitMQ and Redis?
4. **Users:** who may sign in, and should public sign-up/password reset be added?
5. **Launch standard:** is the next milestone a private demo, an internal pilot, or a public release? That choice determines the required monitoring, backups, recovery, and evaluation work.

Keep all passwords and API keys in a secret manager or deployment environment. The frontend build contains public browser code; it must never contain database passwords or private provider keys.

## 9. Source map for developers

| Area | Where to look |
| --- | --- |
| Website and API address | `frontend/src/App.tsx`, `frontend/src/auth.ts` |
| HTTP endpoints and access | `src/main/java/com/researchagent/controller/RunController.java`, `security/SecurityConfig.java` |
| Request creation and ownership | `src/main/java/com/researchagent/service/RunService.java` |
| Queue publication and worker | `src/main/java/com/researchagent/producer/`, `worker/ResearchWorkerConsumer.java` |
| Seven research stages | `src/main/java/com/researchagent/agent/` |
| Database entities and report history | `src/main/java/com/researchagent/entity/`, `service/RunPersistenceService.java` |
| Configuration and local stack | `src/main/resources/application.yml`, `.env.example`, `docker-compose.yml` |
| Versioned migrations | `src/main/resources/db/migration/V1__initial_schema.sql` through `V3__run_progress_events.sql` |

This report was prepared from the current source files and the project's own review notes. Hosted-service details for Supabase were checked against its official [Spring Boot](https://supabase.com/docs/guides/getting-started/quickstarts/spring-boot) and [PostgreSQL connection](https://supabase.com/docs/guides/database/connecting-to-postgres) guides.
