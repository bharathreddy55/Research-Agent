# Sprint 2 evaluation record — 16 December 2026

Base commit: `b66fede` (Sprint 1). This record describes the subsequent local Sprint 2 changes.

## Delivered

- Removed the disabled mock benchmark, which mixed mock model output with live web access and could not establish research accuracy.
- Added seven hand-authored synthetic cases in `evaluation/v1/cases.json` with saved page text, candidate claims, reviewer labels and rationales, generated selections, and expected selections.
- Added `SavedFixtureEvaluationTest`, which exercises production quotation matching, draft parsing, and report rendering. The [evaluation guide](evaluation/v1/README.md) defines each measure and its limits; the live-review template lists artifacts required for future real runs.
- Corrected project documentation that implied the benchmark was current or that proposed quality targets had been measured.

## Offline verification

| Check | Result |
| --- | --- |
| `mvn -q test` | 158 current tests, 0 failures, 0 errors, 0 skipped across 33 suites. An old XML report for the removed benchmark remains in the ignored `target` directory and is excluded from this count. |
| Saved fixture harness | Seven cases; six quote matches, five structurally valid renders, two exact selection matches. Three rendered claims carry the uncertainty wording: one reviewer-labelled supported, one unsupported, one unclear. These counts are synthetic fixture behavior, not product accuracy. |
| `git diff --check` | Passed. |

Fixture SHA-256: `1ECDD0925A75045F884FB8A37F2F1A8AF388261D10AFE754A288F01596FD73A1`.

## Remaining gate

No real model or search provider was evaluated. Before publishing research-quality figures, capture frozen live-run outputs and source snapshots, obtain human support labels, resolve reviewer disagreements, and report the configuration and scoring procedure. That is part of Sprint 6 acceptance. Sprint 3 next builds durable, ordered progress replay.
