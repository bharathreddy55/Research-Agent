# ₹0 private-pilot staging plan

**Chosen route:** Oracle Cloud Always Free Arm VM, one free DuckDNS hostname, Docker Compose, and Caddy HTTPS. No paid cloud upgrade or paid provider plan is part of this plan. This is a limited private pilot, not an availability guarantee. Oracle may have no free VM capacity and may reclaim an idle Always Free VM. Oracle requires card verification and may place a temporary authorization hold that is later removed. Check the Always Free label and account type before creating each resource.

The current Oracle [Always Free allowance](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm) is 2 Arm OCPUs and 12 GiB RAM in the account's home region, with 200 GB total free block-volume storage. [Oracle's signup guide](https://docs.oracle.com/en-us/iaas/Content/GSG/Tasks/signingup_topic-Sign_Up_for_Free_Oracle_Cloud_Promotion.htm) describes the card verification hold. [DuckDNS](https://www.duckdns.org/about.jsp) provides a free subdomain that can point to the VM's public IP.

## Step 1 — HTTPS staging

**Owner:** Create an Oracle Free account without upgrading it. Choose the home region carefully: Always Free compute must run there. Create one Ubuntu `VM.Standard.A1.Flex` instance labelled **Always Free Eligible** with 2 OCPUs, 12 GiB RAM, and the default 50 GB boot volume. Add your SSH public key. In Oracle networking rules, permit inbound TCP 80 and 443 publicly and TCP 22 only from your own IP; leave 5432, 5672, 6379, 8085, and 3000 closed. Register one DuckDNS hostname and point it to the VM's public IPv4 address. Send the VM IP and hostname to the developer; do not send account passwords, private keys, or service credentials in chat.

**Developer:** Verify all container images support ARM64. Install Docker Engine and Compose using [Docker's Ubuntu instructions](https://docs.docker.com/engine/install/ubuntu/). Copy [the Oracle env template](staging.oracle.env.example) to ignored `staging.env`; set the actual hostname, secure account hashes, and local service passwords through a restricted file or secret store. Run [the base Compose file](docker-compose.yml) with [the single-origin HTTPS overlay](docker-compose.staging.free.yml). Caddy routes `/api/*` to Java and all other browser paths to the frontend; PostgreSQL, RabbitMQ, and Redis remain on the private Compose network. The frontend build and backend cookie/CORS configuration use the **same** HTTPS origin. Check certificate, readiness, sign-in, and an API request in the browser. Keep `LLM_PROVIDER=mock` for this infrastructure check, and mark its research output synthetic.

```sh
docker compose --env-file staging.env -f docker-compose.yml -f docker-compose.staging.free.yml config --quiet
docker compose --env-file staging.env -f docker-compose.yml -f docker-compose.staging.free.yml up -d --build
docker compose --env-file staging.env -f docker-compose.yml -f docker-compose.staging.free.yml ps
```

Caddy needs the hostname's DNS record to point at the VM and ports 80/443 reachable to issue a public certificate. See [Caddy's HTTPS requirements](https://caddyserver.com/docs/automatic-https). An Oracle VM outage affects every service on this host. The database and RabbitMQ have Docker volumes; backups still need a separate restore check.

## Step 2 — real free-tier providers

**Owner:** Create a Gemini API key only if the project is eligible for Google's Free tier, with billing disabled. Create a Tavily Researcher free-plan key and leave pay-as-you-go disabled. Add the keys on the VM, never in Git or frontend variables. Google's [pricing page](https://aistudio.google.com/docs/pricing) lists free input/output for eligible models and says Free-tier content may be used to improve Google's products. Tavily's [free plan](https://help.tavily.com/articles/8298987937-billing-credits-usage-limits) currently includes 1,000 credits per month with no card and stops when exhausted unless pay-as-you-go is enabled. Do not use sensitive research data until those provider terms are acceptable.

**Developer:** The repository currently defaults to the discontinued `gemini-1.5-flash` model, so select and verify a currently supported Free-tier model before live testing. Confirm the installed Java integration can call it, then set `GEMINI_MODEL`, `GEMINI_API_KEY`, `TAVILY_API_KEY`, and `LLM_PROVIDER=gemini`. Run a small research query and verify that provider errors fail truthfully rather than falling back to mock output. Free-tier request limits or eligibility may prevent a complete run; record that as a limitation, not a pass.

## Step 3 — hosted acceptance

Use two invited accounts to execute [the Sprint 6 matrix](SPRINT6_ACCEPTANCE.md): ownership denial, browser cookies and CSRF, progress replay, cancellation, failure and empty results, saved reports, versioned PDFs, mobile and keyboard use. Record observed outcomes and redacted logs. A local test or synthetic run cannot mark a real-provider row PASS.

## Step 4 — research quality

Have human reviewers compare real generated claims and quotations with saved source snapshots. Record unsupported interpretations and shared source families. Publish no accuracy percentage from the synthetic fixtures.

## Step 5 — operations

Take a PostgreSQL backup and restore it into a separate database, check a saved run and PDF, verify rollback, connect alert notifications, and agree on retention/deletion rules. Free VM snapshots alone do not establish a consistent database restore. Record each result in the [operations runbook](OPERATIONS_RUNBOOK.md) and [acceptance matrix](SPRINT6_ACCEPTANCE.md).

**If Oracle free capacity or provider eligibility is unavailable:** the no-card alternative is the existing computer with Docker and private HTTPS through Tailscale Serve for a personal, non-commercial pilot. Tailscale's [Personal plan](https://tailscale.com/pricing) is free for up to six users and limited to non-commercial use. It requires the computer to remain on and every reviewer to join the private tailnet. A paid single VM remains the simplest fallback for a dependable hosted pilot.
