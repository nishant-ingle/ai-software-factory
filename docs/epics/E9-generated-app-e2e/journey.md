# E9 — Generated-app E2E verification

## 1. Outcome

E9 makes a generated app prove its declared user journeys in a browser before the factory marks the run complete. The test suite is stored inside that generated project, runs against its own Spring Boot backend and React frontend, and leaves a structured report and failure evidence in the project's `.factory/app-e2e-results/` directory.

## 2. End-to-end walkthrough

Take the confirmed Reading Shelf requirements: one person can list, add, edit, and delete books, with a required title and author and an optional finish date. After the user confirms the requirements, the workflow creates the plan and OpenAPI contract. Before either implementation agent starts, test authoring adds a browser suite to the run workspace.

The generated suite checks that an empty required title is rejected, exercises the book lifecycle through the rendered form, and performs a larger journey with two books: create both, edit and verify one saved value, then delete both. The template's backend health test remains alongside these feature journeys. The generated `playwright.config.js` describes how to start the project's own backend and frontend; the factory does not point the browser at its own UI or API.

After the backend and frontend agents finish, the quality stage runs their unit suites, the backend/frontend API integration check, and then the generated project's Playwright suite. The E2E runner gives the app separate local ports and a fresh in-memory H2 database, starts both servers through Playwright, and launches Chromium. The browser test submits real HTTP requests to that app and checks the resulting screen and persisted data.

When every check passes, the dashboard reports the quality stage as complete and offers the browser evidence. The run workspace retains the JSON report and Playwright's failure artifacts under `.factory/app-e2e-results/`. If a browser assertion or backend response fails, the quality stage uses the retained test output and service logs to assign a backend or frontend repair. The workflow applies its configured repair limit and reruns the full quality suite after each repair. A setup failure or unclear owner remains a visible failed run; it cannot be counted as a pass.

## 3. Story-by-story implementation

### E9-S1 — Author feature journeys before implementation

[`TestAuthoringAgent.java`](../../../backend/src/main/java/dev/softwarefactory/testing/TestAuthoringAgent.java) derives stable browser journeys from the validated plan and the shared app scaffold. The supported shapes have concrete checks:

- CRUD: required-field rejection, add/edit/delete, and multiple-record consistency.
- Read-only catalog search: a matching query, an unmatched query, and a longer search/details/recovery journey using records loaded from the generated API.
- Read-only animated selector: backend options, clear-with-no-selection, selecting and clearing an animated figure, and switching/reselecting options.

Model-authored browser assumptions are replaced with these plan-derived suites, and frontend API contract tests are generated from the plan as well. This prevents a plausible-looking but unrelated test—for example, one that assumes a `Books` heading for an app named Reading Shelf—from becoming the acceptance check. [`TestAuthoringStageHandler.java`](../../../backend/src/main/java/dev/softwarefactory/testing/TestAuthoringStageHandler.java) validates and writes the test manifest and files before implementation. [`BackendIntegrationTestWriter.java`](../../../backend/src/main/java/dev/softwarefactory/testing/BackendIntegrationTestWriter.java) supplies executable checks for planned backend operations.

The generated project's locked Playwright setup is in [`playwright.config.js`](../../../templates/crud-app/playwright.config.js), and [`template.spec.ts`](../../../templates/crud-app/e2e/template.spec.ts) retains a backend-health smoke check. These tests are factory evidence and add no technical controls to the generated app's user-facing UI.

### E9-S2 — Execute generated-app browser tests in isolation

[`GeneratedAppE2ERunner.java`](../../../backend/src/main/java/dev/softwarefactory/runs/GeneratedAppE2ERunner.java) validates that the generated project has a Playwright suite, clears any stale report, selects separate local backend and frontend ports, and supplies a unique in-memory database URL. It runs the generated project's locked dependencies and browser command with a sanitized child-process environment and bounded execution output.

The generated Playwright configuration starts the generated Spring Boot and Vite servers with server reuse disabled. The browser uses Chromium, retains traces and video on failure, and writes a JSON report. The runner validates that report's freshness, size, structure, test count, and statuses; a missing, malformed, skipped, flaky, or failing test cannot become a quality pass.

[`QualityStageHandler.java`](../../../backend/src/main/java/dev/softwarefactory/runs/QualityStageHandler.java) treats generated-app E2E as a required quality check after the unit and API integration checks. [`RunService.java`](../../../backend/src/main/java/dev/softwarefactory/runs/RunService.java), [`RunArtifactService.java`](../../../backend/src/main/java/dev/softwarefactory/runs/RunArtifactService.java), and [`RunsController.java`](../../../backend/src/main/java/dev/softwarefactory/runs/RunsController.java) expose the check and package its report and browser evidence. The dashboard renders the result from [`App.jsx`](../../../frontend/src/App.jsx).

### E9-S3 — Repair application failures and verify again

When a test fails, the runner combines Playwright output with the generated backend and frontend logs. Assertions tagged as backend data or API failures route to backend-dev; browser interaction and rendering assertions route to frontend-dev. Missing browsers, port conflicts, timeouts, and other setup failures have no developer owner and remain failures for review.

[`GenerationWorkflowImpl.java`](../../../backend/src/main/java/dev/softwarefactory/runs/GenerationWorkflowImpl.java) performs the bounded repair loop. Each repair is followed by the complete quality stage, including the complete generated-app suite, so a change cannot pass based only on the failed test that triggered it. Run artifacts preserve the failed report for diagnosis.

## 4. Important implementation choices

- The plan and shared scaffold define the browser journeys. This avoids treating model-written test code as proof when it contains unsupported selectors, sample records, or routes.
- The browser tests use the generated app's real backend and database. Unit tests and API-only checks remain useful, but they do not substitute for clicking through the rendered app.
- Each run uses local ephemeral ports and a unique in-memory database so generated-app checks do not reuse the factory's default ports or data.
- The runner requires fresh, structured Playwright evidence instead of trusting only the shell exit code.
- E9 executes inside E4's quality stage and repair loop; it does not introduce another orchestration stage.

## 5. Failure and recovery paths

E9's authoring tests found two examples of why browser verification needs executable, plan-derived contracts: a model-authored Reading Shelf test asserted a Books-only heading, and a model-authored frontend API test reversed the `apiRequest` method/path arguments. The authoring stage now replaces model-authored browser suites and API contract tests with factory-generated checks for the validated plan. Regression tests cover both cases.

The live verification also caught an isolation mistake in the test setup. Two local factory API workers were briefly polling the same Temporal task queue while writing to different H2 databases, which left one database with stale `RUNNING` stage rows even though its generated-app checks had passed. I stopped the extra worker and reran the CRUD journey with one API worker and one database; the run then showed all stages as `COMPLETED`. This was a test-environment configuration issue, not a generated-app defect.

If the generated app's own feature journey fails, the relevant developer agent receives the test evidence and the full quality suite runs again after its repair. If test setup cannot run or no owner can be established, the factory leaves the run failed rather than claiming delivery.

## 6. Verification trail

The following checks completed on 2026-12-14:

- `mvn -q -f backend/pom.xml clean test` — 210 tests passed, with no failures, errors, or skips. The integration tests bind temporary loopback ports, so this run used the local-network permission required by those tests.
- `npm test -- --run` — 22 frontend tests passed.
- `npm run build` — Vite production build passed.
- Outer factory Playwright journey in [`preflight-matrix.spec.js`](../../../frontend/e2e/preflight-matrix.spec.js) — Reading Shelf completed through app generation, generated-project quality, and real browser CRUD operations. Run `59034d25-7808-4802-ac74-77305a82063c`; all seven workflow stages completed.
- Outer factory Playwright journey in [`manupedia.spec.js`](../../../frontend/e2e/manupedia.spec.js) — ManuPedia generated and its real catalog search, details, and empty-results behavior passed. Run `28fc5f2d-36ec-4523-9470-119f999f6821`.
- Outer factory Playwright journey in [`figure-selector.spec.js`](../../../frontend/e2e/figure-selector.spec.js) — Critter Parade generated and its backend-supported choices, animated canvas, clear, and reselect behavior passed. Run `f99c1eb6-8bd7-4643-be9c-386cb2250757`.
- Each of those three generated projects passed backend, frontend, API integration, and generated-app E2E quality checks. Each generated-app report has 4 expected tests, 0 skipped, 0 unexpected, and 0 flaky. The Reading Shelf report includes the empty-required-field test, the CRUD journey, the multi-record edit/delete journey, and the template health test.

The generated project workspaces and their inspectable reports are in `/private/tmp/ai-software-factory-e9/output-projects-11/59034d25-7808-4802-ac74-77305a82063c/` for the final Reading Shelf run and `/private/tmp/ai-software-factory-e9/output-projects-10/` for the ManuPedia and Critter Parade runs. In each project, inspect `.factory/quality-checks.json`, `.factory/app-e2e-results/report.json`, and, for failures, the adjacent Playwright trace/video and service logs.

Relevant regression tests are [`TestAuthoringAgentTest.java`](../../../backend/src/test/java/dev/softwarefactory/testing/TestAuthoringAgentTest.java), [`TestAuthoringStageHandlerTest.java`](../../../backend/src/test/java/dev/softwarefactory/testing/TestAuthoringStageHandlerTest.java), [`GeneratedAppE2ERunnerTest.java`](../../../backend/src/test/java/dev/softwarefactory/runs/GeneratedAppE2ERunnerTest.java), [`RunArtifactServiceTest.java`](../../../backend/src/test/java/dev/softwarefactory/runs/RunArtifactServiceTest.java), and [`RunServiceTest.java`](../../../backend/src/test/java/dev/softwarefactory/runs/RunServiceTest.java).

## 7. Handoff and limits

E4 now treats generated-app browser journeys as required acceptance checks and sends failures through the existing bounded E3B repair loop. E5 exposes their status and downloadable evidence to the user. E6 and E8 can build on these checks for broader multi-revision and pre-flight coverage.

The current Playwright journeys cover the supported generated CRUD, local catalog-search, and animated-selector shapes. They exercise confirmed representative behavior and negative cases; they do not prove the absence of every defect, cover every browser/device combination, or replace user review. Requests outside the implemented templates remain subject to the E8 pre-flight gate.
