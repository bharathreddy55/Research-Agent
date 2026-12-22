# Your next steps for the private pilot

The project has passed local checks with disposable accounts and services. A hosted pilot still needs real infrastructure, provider credentials, and acceptance checks. The owner chose the [₹0 Oracle staging plan](ZERO_COST_STAGING_PLAN.md). This page is the short owner-facing checklist; the [engineering checklist](REMAINING_WORK.md) and [acceptance record](SPRINT6_ACCEPTANCE.md) contain the details. The current plan is an invite-only pilot with one backend instance.

## 1. Provide the pilot environment

- [ ] Create an Oracle Always Free Arm VM and one free DuckDNS hostname. Share only the public VM IP and hostname with the developer; keep account and SSH secrets private.
- [ ] Run PostgreSQL, RabbitMQ, and Redis privately in Docker alongside the app. The [Oracle staging example](staging.oracle.env.example) lists the required values. Managed services can be added later; Supabase can supply PostgreSQL but does not replace the other services or the Java backend.
- [ ] Provide real AI and search provider credentials through the hosting secret store. The local stack uses a mock AI provider and does not have working live search credentials.
- [ ] Provide two disposable invited accounts. Decide how accounts are created, reset, and revoked.
- [ ] Choose where backups go, how long they are retained, where alerts are sent, and how long research data is kept.

Keep credentials out of Git, chat, and frontend configuration. Give the developer access through the hosting platform or its secret store.

## 2. Connect and deploy the app

- [ ] Deploy the frontend and one backend behind HTTPS. Connect the backend privately to PostgreSQL, RabbitMQ, and Redis. Use [the base Compose file](docker-compose.yml), [single-origin HTTPS overlay](docker-compose.staging.free.yml), and [operations runbook](OPERATIONS_RUNBOOK.md).
- [ ] Set `VITE_API_ORIGIN` and `AUTH_ALLOWED_ORIGINS` to the same HTTPS hostname when building the frontend and starting the backend. Set `AUTH_COOKIE_SECURE=true` so sign-in cookies work.
- [ ] Restore a database backup into a separate database before deploying. Check migrations, health, alert delivery, and the rollback image. Record the deployed commit and image digest.

## 3. Accept the hosted pilot

- [ ] Sign in with both accounts. Confirm that each user sees only their own research, reports, progress stream, and PDFs. Check logout, session expiry, and cookie behavior on the HTTPS site.
- [ ] Finish a small research run with real AI and search providers. Review the saved sources, exact quotations, caveats, report versions, and PDFs. A quotation-origin label does not prove that a claim is true or independently supported.
- [ ] Reload during a run, cancel queued and active runs, and check provider failure and empty-result messages. Confirm that outages and restarts recover without changing a completed result incorrectly.
- [ ] Check desktop and mobile use, keyboard and screen reader access, alerts, and a restored backup. Have a human reviewer assess real report claims against their sources.
- [ ] Record evidence and PASS/FAIL results in [the Sprint 6 acceptance matrix](SPRINT6_ACCEPTANCE.md). Local checks do not count as hosted acceptance.

The pilot is ready only after these checks pass and the owner approves the operating and data retention decisions.
