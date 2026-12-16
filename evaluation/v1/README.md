# Saved-fixture research evaluation, version 1

This is a **harness validation set**, not a measurement of ResearchAgent's real-world accuracy. All seven source snapshots, candidate claims, reviewer labels, and generated claim selections in `cases.json` are hand-authored synthetic examples. No live model or search provider produced them. The dataset deliberately contains incorrect outputs so the evaluation can show different failure modes.

## Reproduce

From the repository root:

```powershell
mvn -q '-Dtest=SavedFixtureEvaluationTest' test
```

The test reads `evaluation/v1/cases.json` and calls the production quotation matcher, report-draft parser, and grounded report renderer. It emits a one-line `fixture-v1` summary in Maven's output and writes a Surefire report. No network, credentials, or changing web pages are needed.

## Measures and interpretation

| Measure | Exact definition | What it cannot establish |
| --- | --- | --- |
| Quote matched | The submitted quotation is accepted against the saved source text by `EvidenceValidator`. | Whether the source is reliable or the candidate statement is supported. |
| Citation valid | The generated selection can be rendered only from a validated claim ID and saved snapshot. Empty selections are structurally valid. | Whether a selected claim is true, useful, or complete. |
| Selection matched | Generated `findingClaimIds` exactly equal the reviewer-expected IDs in the case. | Accuracy beyond these illustrative examples. |
| Rendered support labels | Count of rendered selections whose reviewer label is `SUPPORTED`, `UNSUPPORTED`, or `UNCLEAR`. These labels are authored in `cases.json` with rationales. | Automated factual verification; the renderer does not decide these labels. |
| Uncertainty shown | A rendered selected claim carries the current unassessed-interpretation and independence wording. | Whether a reader will understand or act on the warning. |

The reference result for this seven-case fixture is: **6 quote matches, 5 structurally valid rendered selections, 2 exact selection matches, and 3 rendered claims with uncertainty wording**. Those three rendered claims have reviewer labels **1 supported, 1 unsupported, 1 unclear**. These counts describe the synthetic fixture and are deliberately not a product quality percentage.

## How to add a real evaluation run

1. Fix the application commit, selected provider/model configuration, search configuration, and date. Run a set of saved questions against the intended environment. Record the run IDs and raw API outputs for run, trace, sources, claims, report, and evidence manifest. Save the source text snapshots and their hashes; do not rely on web pages remaining unchanged.
2. Have at least one reviewer label each candidate statement against the cited passage as `SUPPORTED`, `UNSUPPORTED`, or `UNCLEAR`, with a written rationale. Review source reliability and editorial/study independence separately. A second reviewer should resolve disagreements before publishing aggregate figures.
3. Define the question set and expected findings before inspecting model selections. Store the raw generated selections and report alongside the labels, including failures and empty outputs. Keep private source data and credentials out of the public repository.
4. Run the evaluator over the frozen dataset, publish the case count, definitions, exclusions, disagreements, configuration, and full results. Report quotation provenance, citation structure, support, uncertainty, and completeness separately. Do not turn a quotation match into a truth or independence score.

`live-review-template.json` lists the required fields for a future captured run. It is a template, not a completed evaluation. Real-provider accuracy remains unmeasured until reviewed run artifacts exist.
