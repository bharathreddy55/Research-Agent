# Sprint 1 evidence and labels record

Recorded 16 December 2026. This is offline acceptance for source grouping and the wording emitted by the application. Browser and hosted-provider checks remain in the later acceptance sprint.

## Evidence rule

A saved quotation can establish where text appeared. It does not prove the claim's interpretation, the source's reliability, or independent support. The verifier groups candidate source families by registrable domain, configured publisher, or copied content and leaves distinct families `INDEPENDENCE_UNCONFIRMED`. No new claim receives automatic `VERIFIED` status from different hostnames.

Current report responses expose `evidenceAssessment: QUOTATION_ORIGIN_ONLY`; older reports with no matching evidence policy expose `LEGACY_UNASSESSED`. Claim responses expose `assessmentStatus` instead of the historical raw status. The stored confidence score and count fields remain in the database for compatibility but are omitted from the run/report JSON and from dashboard/PDF quality labels. This is an intentional API response change for clients that used those legacy fields.

## Checks

| Check | Result | What it covers |
| --- | --- | --- |
| `SourceIndependencePolicyTest` | 3 passed | Subdomains, shared publisher groups, copied text, distinct candidate families, and altered quotation provenance. |
| `VerifierAgentTest` | 3 passed | Hostname-only claims stay unverified; valid direct candidate links still do not establish independence; shared publisher collapses candidate families. |
| `EvidenceAssessmentApiTest` | 2 passed | Current and legacy labels; legacy confidence/status fields are absent from JSON. |
| `PdfReportServiceTest` | 3 passed | PDF output and current/legacy evidence wording; old percentages are absent. |
| Full `mvn -q test` | 158 tests, 0 failures, 0 errors, 1 skipped | Offline Java suite. The skipped test is the withdrawn mock benchmark. |
| `npm run build` | Passed | TypeScript and production frontend bundle. |
| `git diff --check` | Passed | Whitespace check. |

## Remaining limits

- Different candidate families are still **not** confirmed independent. A separate support and publisher/study-origin assessment is needed before factual verification can be claimed.
- Copy detection is heuristic and may miss rewritten syndication or a shared underlying study.
- The browser layout, generated PDF appearance with a complete real report, real providers, and hosted PostgreSQL have not been accepted here. These are included in the end-to-end sprint.
