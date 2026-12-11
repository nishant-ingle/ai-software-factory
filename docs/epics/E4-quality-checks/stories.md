# E4 — Quality checks and repair

## Epic outcome

After E2 produces an approved plan and API contract, the tester writes tests before E3 implementation begins. After backend-dev and frontend-dev implement against them, E4 runs the checks, records evidence, and coordinates a bounded repair loop. The tester owns test definitions and acceptance decisions; E3 agents own application code changes.

### E4-S0 — Author tests before implementation (TDD)

**Story:** As the factory, I can turn the approved plan, API contract, and acceptance criteria into tests before implementation starts.

**Prerequisites:** E2-S2 and E3-S1. **Features:** Test plan; backend unit/integration tests; frontend component/API tests; contract and end-to-end scenarios; criteria-to-test mapping. **Steps:** Read approved plan and contract → identify verifiable criteria → create test files in the run workspace → validate manifest and paths → mark test-authoring stage complete.

**Acceptance criteria:** Tests are created before E3 implementation activities start; each required criterion maps to tests or is explicitly marked manual/unautomated; backend and frontend tests target the agreed API contract; agent reports files and expected initial red/failing status before code exists; implementation agents preserve the tests.

**Unit/integration tests:** Criteria-to-test trace completeness; valid test manifest; path-boundary enforcement; deterministic generation from stubbed output; workflow ordering proves E4-S0 precedes E3-S3/E3-S4.

**UI/UX:** No direct user screen required; test plan and criteria mapping are available as run artifacts.

### E4-S1 — Run backend and frontend checks

**Story:** As a user, I can tell whether the generated project builds and its tests pass.

**Prerequisites:** E3-S3 and E3-S4. **Features:** Execute known commands in the run workspace; capture exit code, duration, and logs. **Steps:** Define supported commands → implement check activity → enforce timeout → persist structured results.

**Acceptance criteria:** Backend and frontend checks run; results are attached to the run; timeout/nonzero exit is reported; status is pass/fail/not-run; logs identify the command and stage.

**Unit/integration tests:** Result classification; timeout; nonzero exit; missing command; output truncation/retention behavior.

**UI/UX:** Return concise summary plus expandable logs; communicate not-run separately from failed.

### E4-S2 — Verify backend/frontend integration

**Story:** As a user, I can trust that the generated frontend can use the generated backend together, not just that each side builds independently.

**Prerequisites:** E3-S3 and E3-S4. **Features:** Start the generated backend and frontend in a test environment; verify the shared API contract and at least one end-to-end CRUD journey. **Steps:** Define a minimal integration scenario → launch services with test configuration → wait for readiness → run API contract and browser/API smoke checks → capture results and logs.

**Acceptance criteria:** Backend and frontend start together using documented configuration; frontend requests match the generated API contract; at least one representative create/read/update/delete workflow succeeds end to end; service startup or integration failures are reported distinctly from unit/build failures; test uses isolated test data and does not require external production services.

**Unit/integration tests:** API contract mismatch detection; readiness timeout; successful CRUD smoke flow; backend unavailable; frontend request error; cleanup of test data and processes.

**UI/UX:** Surface an “integration” check separately in the quality report so users can distinguish app wiring failures from isolated backend/frontend failures.

### E4-S3 — Repair failures with a bounded agent attempt

**Story:** As the factory, I can pass relevant test failures to the responsible agent and rerun checks a limited number of times.

**Prerequisites:** E4-S1 and E4-S2. **Features:** Failure summary; targeted repair activity; maximum repair count; rerun checks. **Steps:** Map failures to owning agent → build repair input → invoke repair activity → rerun checks → stop on pass or attempt limit.

**Acceptance criteria:** Repair receives only relevant failed criteria and check output; findings are routed to backend-dev or frontend-dev based on ownership; attempt count is bounded/configurable; every repair and recheck is recorded; checks rerun after each repair; loop exits successfully only when all required acceptance criteria pass; at the limit, run exits failed with remaining failures; no infinite retry.

**Unit/integration tests:** Failure routing to each E3 agent; attempt limit; pass-after-repair; continued failure exits failed; checks always rerun after repair; repair activity error handling.

**UI/UX:** Show repair attempts in run history with outcome.

### E4-S4 — Decide whether to accept, repair, or fail

**Story:** As the factory, I can decide from check results whether the generated app is accepted, needs a targeted repair, or has exhausted its repair budget.

**Prerequisites:** E4-S1, E4-S2, and E4-S3. **Features:** Required-criteria evaluation; failure ownership mapping; explicit loop outcome (`ACCEPTED`, `REPAIR_REQUIRED`, `REPAIR_LIMIT_REACHED`). **Steps:** Map checks to acceptance criteria and owning area → evaluate all required criteria → return accept/repair/fail decision → let Temporal route repair and rerun.

**Acceptance criteria:** Accept only when every required criterion has passing evidence; each failure maps to an owning agent or is marked unassigned; unassigned or ambiguous failures stop for review/failure rather than being sent arbitrarily; loop counter is durable across workflow retries; repair limit produces terminal failure.

**Unit/integration tests:** All-pass acceptance; one failure requests repair; ownership mapping; unassigned failure; durable loop counter; limit reached outcome.

**UI/UX:** Show the user whether checks passed, repair is underway, or the repair limit was reached.

### E4-S5 — Produce final quality report

**Story:** As a user, I can inspect which checks passed, failed, or could not run.

**Prerequisites:** E4-S1, E4-S2, E4-S3, E4-S4. **Features:** Aggregate check results, repair history, and remaining failures. **Steps:** Define report schema → aggregate activity results → persist artifact → expose through run API.

**Acceptance criteria:** Report is generated for successful and failed runs; every check has a status and evidence reference; report summarizes unresolved failures; report does not claim unrun checks passed.

**Unit/integration tests:** Aggregation across check statuses; empty/not-run suite; repair history inclusion; serialization stability.

**UI/UX:** Summary first, detailed evidence on demand; provide actionable failure text.
