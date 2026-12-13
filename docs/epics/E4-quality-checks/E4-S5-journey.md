# E4-S5 — Final quality report journey

## Outcome

Every terminal run now has a durable quality report that combines backend, frontend, and integration check evidence with repair history, quality decisions, and unresolved failures. Run details expose the report through the API and show its summary before the detailed evidence.

## Walkthrough

When the workflow finishes successfully, GenerationActivitiesImpl calls QualityReportService before marking the run COMPLETED. When any workflow error is terminal, failRun calls the same service before writing FAILED. This covers failures before quality work begins as well as a repair limit or an unassigned quality finding.

The report service reads the latest quality-check artifact and loads durable repair and decision history from the database. It emits one entry for each required check. If a check has no evidence, it is explicitly marked NOT_RUN with a reference to its report entry; it is never promoted to PASS. Attempted checks link to their corresponding entry in quality-checks.json. Any non-PASS result appears in unresolvedFailures with its check name, status, actionable summary, and evidence reference. A terminal generation error with no failed check evidence is included as a generation failure.

The assembled versioned JSON report is written atomically to .factory/quality-report.json. RunService reads it for the run detail response, alongside the check, repair, and decision histories. The UI shows the run outcome and report summary first, lists unresolved failures, then leaves detailed checks and repair output available in expandable sections.

## Story implementation

- QualityReportService.java aggregates persisted checks, repair entries, and decision entries, fills missing required checks as NOT_RUN, and writes the report atomically.
- GenerationActivitiesImpl.java generates the report before completing or failing the persisted run.
- RunService.java includes the report in the run API response and rejects unsafe report paths.
- App.jsx displays the final summary and unresolved failures ahead of detailed check evidence.
- GenerationActivitiesImplTest.java verifies success aggregation, failed-run NOT_RUN behavior, repair and decision history, and evidence references; RunServiceTest.java verifies API exposure.

## Verification trail

- Full backend suite: 96 tests, 0 failures, 0 errors, 0 skipped.
- npm --prefix frontend run build — passed.
- git diff --check — passed.

## Handoff and limits

The report is a local workspace artifact at .factory/quality-report.json and is returned by GET /api/runs/{id}. It covers local generation checks and does not include external deployment or production telemetry.
