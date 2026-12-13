# E4 — Quality checks and repair

## Outcome

E4 completes the generation flow with executable backend, frontend, and integration checks; an owner-directed bounded repair loop; explicit acceptance decisions; and a durable quality report on both successful and failed runs.

## End-to-end walkthrough

The confirmed requirements have already passed planning, test authoring, workspace setup, and application generation. Temporal advances the run to QUALITY and the user sees each resulting check independently.

The check runner executes Maven tests in the generated backend directory and the frontend's Vitest suite in its own directory. Each result captures the fixed command, stage, exit code, elapsed time, summary, and bounded output. Missing directories or commands become NOT_RUN, timeouts and nonzero exits become FAIL, and only zero-exit checks become PASS. The evidence is stored in .factory/quality-checks.json and attached to the run detail response.

The integration runner reads the shared OpenAPI artifact and verifies the generated frontend API client's method/path list matches it. It starts the generated Spring Boot backend with a unique in-memory H2 database and a local Vite server, waits for backend health and the frontend ready signal, then loads the generated API client with a run-specific backend URL. That client performs create, list, read, update, delete, and deleted-item verification against the live backend. The test data is isolated, service logs are retained, and both local processes are stopped even when a check fails.

When a required check fails, the quality evaluator maps it to BACKEND or FRONTEND only if the failed set has one unambiguous developer owner. A clear owner with repair budget remaining receives the failed criterion and relevant check output through its existing generation handler. Temporal records the repair start and outcome, records the next quality attempt, and runs all checks again. A repaired run is accepted only after the new quality evidence passes. The loop ends in failure at its configured repair limit; ambiguous and unassigned findings stop for review/failure without arbitrary agent routing.

On either terminal outcome, the workflow aggregates the latest check artifact, repairs, decisions, and unresolved failures into .factory/quality-report.json. Missing checks are explicitly reported as NOT_RUN with evidence references. Run details expose the report and the UI presents the outcome and unresolved summary before expandable logs and history.

## Story-by-story implementation

### E4-S1 — Run backend and frontend checks

CommandCheckRunner executes the fixed commands with a timeout, drains subprocess output while retaining a bounded log, removes factory credential variables from the child process environment, and classifies PASS, FAIL, and NOT_RUN. The integration runner applies the same environment filter to its generated backend, frontend, and Node smoke-test processes. QualityStageHandler writes structured backend and frontend check evidence. RunService attaches it to the run API; the UI presents concise results with expandable commands and logs. See [the S1 walkthrough](E4-S1-journey.md).

### E4-S2 — Verify backend/frontend integration

IntegrationCheckRunner validates OpenAPI/frontend-client parity, starts the two generated local services, uses isolated H2 state, and exercises CRUD through the generated frontend API client. It records startup/integration failures separately from the independent backend and frontend results and terminates services on every path. See [the S2 walkthrough](E4-S2-journey.md).

### E4-S3 — Repair failures with a bounded agent attempt

GenerationWorkflowImpl routes only assigned failures to backend-dev or frontend-dev. It passes the selected failed criterion and check details into the matching E3B stage. Each repair and recheck is durable, visible in the run API/UI, and bounded by factory.temporal.max-repairs. Repair failures and limit exhaustion terminate rather than loop indefinitely. See [the S3 walkthrough](E4-S3-journey.md).

### E4-S4 — Decide whether to accept, repair, or fail

QualityDecisionEvaluator returns ACCEPTED, REPAIR_REQUIRED, REPAIR_LIMIT_REACHED, or REVIEW_REQUIRED. The workflow persists one decision per quality attempt and acts on it. QualityStageHandler leaves mixed-owner and integration failures unassigned. Temporal replay preserves the decision and attempt sequence. See [the S4 walkthrough](E4-S4-journey.md).

### E4-S5 — Produce final quality report

QualityReportService writes a versioned terminal artifact on success and failure. It aggregates all required check statuses and evidence references, repair history, decisions, and unresolved failures; missing checks remain NOT_RUN. The run API and UI expose the summary first and details on demand. See [the S5 walkthrough](E4-S5-journey.md).

## Important implementation choices

- Temporal owns sequencing, retries, repair attempt count, and replayable decision transitions; activities perform process execution and persist run artifacts/history.
- The test owner defines required checks and acceptance evidence. Developer agents receive only owner-matched repair findings.
- Generated project commands are fixed by the factory. Each application uses its own run workspace and an isolated in-memory database for integration smoke tests.
- Quality check logs are bounded. Repair and decision records are stored separately from stage history so the API can show attempts and outcomes directly.
- The final report is atomically written as a local workspace artifact and also returned through GET /api/runs/{id}.

## Failure and recovery paths

- Missing required project directories or absent check evidence are NOT_RUN; the report does not imply they passed.
- A timeout or nonzero command exit is FAIL with command context and captured output.
- Backend/frontend startup, readiness, or contract-driven CRUD errors fail the integration check and retain service logs.
- A clearly assigned finding may trigger one bounded targeted repair at a time; successful repair is always followed by another full quality pass.
- Ownerless or mixed-owner findings become REVIEW_REQUIRED. The repair limit becomes REPAIR_LIMIT_REACHED. Neither path dispatches an arbitrary developer.
- If generation ends before checks can execute, the terminal report is still emitted with all required checks marked NOT_RUN and the generation failure summary.

## Verification trail

- Full backend suite: 96 tests, 0 failures, 0 errors, 0 skipped.
- Frontend production build: passed.
- E4-S2 integration fixture starts Spring Boot and Vite, drives CRUD through the generated client against the live backend, and verifies both service ports close.
- Temporal workflow tests cover backend/frontend routing, repair context, rechecks, replay, unassigned findings, repair failures, and attempt-limit termination.
- Report persistence tests cover completed and failed runs, evidence references, repair/decision aggregation, and NOT_RUN classification.
- Story-level evidence is recorded in the linked journey files.

The integration fixture observes Vite readiness from its startup output because HTTP requests to that test server's local port time out in the test runtime despite Vite reporting a successful bind. The generated API client itself was exercised over HTTP against the live backend; no production or external service is contacted.

## Handoff and limits

E4 leaves the run with a terminal report, check artifacts, repair history, decision trail, and generated project workspace ready for E5's dashboard and handoff. Checks run locally and do not claim deployment, production health, or external-service coverage.
