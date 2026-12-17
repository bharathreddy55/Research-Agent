# ResearchAgent dashboard

React and Vite frontend for the ResearchAgent API. Users sign in with administrator-provisioned accounts, launch research, follow saved progress, and view their own reports, sources, evidence, traces, and PDFs.

## Local development

Install Node dependencies with `npm ci`, then run `npm run dev`. The browser API origin defaults to `http://localhost:8085`. To point at a different backend, create an ignored `.env.local` containing `VITE_API_ORIGIN=https://api.example.test` before starting Vite or building. This value is compiled into the browser bundle, so it must be a public browser-facing origin and never contain credentials.

The backend must allow the frontend's exact origin through `AUTH_ALLOWED_ORIGINS`, and both services need HTTPS on a shared site for the current SameSite cookie policy in a hosted environment. The dashboard uses the session cookie and CSRF endpoint automatically. Browser sign-in does not create accounts; see the root README for account provisioning.

## Checks

Run `npm run lint` and `npm run build` from this folder. These check code quality and TypeScript/build output; they do not prove that login, live streams, report retrieval, or PDF download work against a hosted backend. Use the root [Sprint 6 acceptance record](../SPRINT6_ACCEPTANCE.md) for those checks.
