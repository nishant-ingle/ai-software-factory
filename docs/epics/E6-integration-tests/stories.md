# E6 — Factory integration tests

## Epic outcome

Provide repeatable browser-driven integration coverage for the factory's most important user journeys. The suite uses the real React UI, Spring API, Temporal workflow service, and configured requirements/planning/code-generation provider to verify requirements persistence, explicit confirmation, multiple revisions, generated project quality, and project handoff.

## Epic completion acceptance criterion

After all E6 stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). The journey must walk through the browser test setup and each user scenario, describe the real services involved, and link to the test and configuration files plus the verification results. State external prerequisites and limitations accurately; do not imply that Playwright starts the API or Temporal service when it does not.

### E6-S1 — Configure the browser integration test runner

**Story:** As a developer, I can run repeatable browser integration tests against the local factory stack.

**Prerequisites:** E1–E5 implemented. **Features:** Playwright Chromium runner; Vite test web server; API/UI URL configuration; failure traces, screenshots, and video. **Steps:** Add Playwright dependency and command → configure the E2E directory and Chromium project → start or reuse Vite → accept configurable API/UI addresses → retain diagnostics on failure.

**Acceptance criteria:** `npm --prefix frontend run test:e2e` discovers the browser suite; Playwright starts an isolated Vite server on port 5174 by default; `FACTORY_E2E_API_URL` configures test-side API requests and, by default, Vite's `VITE_API_PROXY_TARGET`; `VITE_API_PROXY_TARGET` can override that target; `FACTORY_E2E_UI_URL` can select an already available alternate UI address; tests use Chromium and run serially; failures retain a trace, screenshot, and video; API and Temporal remain explicit external prerequisites.

**Unit/integration tests:** Run the E2E suite against a local API and Temporal service; verify the runner launches Vite and reports browser failures with diagnostics.

**UI/UX:** Tests use the same accessible labels and buttons a user sees; no test-only product controls are added to the application.

### E6-S2 — Verify requirements conversation recovery and confirmation boundary

**Story:** As a user, I can return to an in-progress requirements conversation after reloading the page and continue toward confirmation without accidentally starting generation.

**Prerequisites:** E5-S1 and E5-S2. **Features:** Prompt submission; requirements conversation; reload recovery; clarified structured draft; open-question resolution; confirmation readiness. **Steps:** Start a browser session → submit a concrete app prompt → reload the draft → clarify requirements → reload again → assert the current draft and transcript remain available and no run exists before confirmation.

**Acceptance criteria:** The session identifier, initial prompt, and clarified draft survive reloads; the displayed structured requirements retain key fields and screens; open questions are empty and confirmation is enabled after clarification; the factory has not created a run until the user explicitly confirms.

**Unit/integration tests:** The Playwright scenario `user resumes a requirements chat after reload and keeps its clarified draft` covers the session and draft persistence path.

**UI/UX:** The test interacts with the chat, draft, open-question, and confirmation controls through their accessible names and labels.

### E6-S3 — Verify multi-revision generation and project handoff

**Story:** As a user, I can confirm an app, revise its requirements more than once, and receive a separate completed project for each confirmed revision.

**Prerequisites:** E5-S1 through E5-S5; running API and Temporal services; a configured LLM provider; local Maven and npm tooling used by generated-project quality checks. **Features:** Real user-like chat turns; explicit submissions; independent revision sessions and runs; workflow/quality polling; ZIP verification and UI download. **Steps:** Confirm a water-tracking app → revise it into a garage vehicle manager and confirm → add vehicle fields in a second revision and confirm → wait for all runs → inspect each quality report and archive → download the final project from the UI.

**Acceptance criteria:** Browser interactions use the real UI and do not intercept application or model requests; unanswered requirements are resolved before confirmation; all three confirmed revisions have distinct session and run IDs; each run reaches COMPLETED with a passing quality report and a readable project ZIP containing the README, backend Maven project, and frontend package; the final project is downloadable through the UI; a failed run reports its ID, failed stage, and error summary.

**Unit/integration tests:** The Playwright scenario `user creates a water app, revises it into a garage app, then refines it again` exercises the full journey. Set `FACTORY_E2E_API_URL` for test requests and the default Vite proxy target; set `VITE_API_PROXY_TARGET` to override the UI's proxy destination. `FACTORY_E2E_UI_URL` can select an already available alternate UI address.

**UI/UX:** The test follows the user's requirements chat, explicit confirmation, revision, progress, quality, and download path. It verifies project handoff through the visible UI as well as each run's API/archive result.

### E6-S4 — Run a generated project through its user interface

**Story:** As a user, I can open the generated project itself and use its primary workflow after the factory reports completion.

**Prerequisites:** E6-S1 and E6-S3; a completed generation run; local Java/Maven and Node/npm toolchains. **Features:** Shared factory journey helpers; launch an isolated generated backend and Vite frontend on dynamically selected ports; seed data required by confirmed external-data assumptions; browser checks against the generated app. **Steps:** Create and confirm a representative app through the factory UI → wait for its quality run → launch the generated project → prepare its assumed local catalog data → exercise the generated app in Chromium → stop both processes.

**Acceptance criteria:** The test uses the real factory UI/API/Temporal/model path; generated project processes run separately from the factory services; test data matches the confirmed app schema and is preloaded into the generated local database before the app opens, then verified through its API; Chromium exercises the generated app's primary user journey and verifies visible results; a confirmed single-search-screen requirement produces only that search experience, with no added CRUD/detail screen; failure output includes the run ID, failed stage, and actionable error; spawned processes are stopped even when an assertion fails; journey helpers and app launch utilities are reusable by additional generated-app cases.

**Unit/integration tests:** A ManuPedia search journey creates the confirmed CatBreed model, adds a Flyway seed migration to the generated project, starts the generated Spring Boot and React apps, verifies the 50-record catalog through the generated API, and checks that a local query returns the three best matching breeds with their details.

**UI/UX:** Use accessible roles and labels in both the factory and generated-app assertions. Keep factory and generated-app browser interactions visibly distinct in the test report.

### E6-S5 — Verify a generated Three.js selector app

**Story:** As a user, I can select a supported figure in a generated one-page app, watch its locally rendered 3D figure roam across the screen, and clear it.

**Prerequisites:** E6-S1 and E6-S4; the planner and frontend scaffold support one-page read-only selectors; the generated frontend template includes Three.js. **Features:** Confirm a single-page selector through the real factory UI; infer a one-field figure entity; seed and verify the backend's supported figure list; launch the generated project; render and animate a local Three.js scene; clear the active scene. **Steps:** Prompt for a Horse/Dog/Cat selector → resolve and review requirements → confirm and generate → wait for passing factory quality checks → start the generated Spring/React app → verify its collection API → select a figure → verify a full-viewport WebGL animation → select another figure while the scene is active → Clear and verify the scene is removed.

**Acceptance criteria:** The run uses the real requirements UI, planner, Temporal workflow, generation agents, and quality gate; the confirmed snapshot has exactly one selector screen and an inferred `SupportedFigure.name` field; the generated API returns exactly Horse, Dog, and Cat; the generated UI shows only accessible selection controls and Clear, without CRUD controls; selecting a figure creates a full-viewport Three.js canvas with changing rendered frames and visible selected-name status; selection buttons remain operable while the scene is active; Clear removes the scene and restores the no-selection state; no external model or asset request is made; generated processes stop after the browser journey and the output project remains under `output-projects/<run-id>`.

**Unit/integration tests:** `frontend/e2e/figure-selector.spec.js` exercises the full factory and generated-app journey. `FrontendCrudScaffoldWriterTest` checks the read-only selection and animated-scene scaffold; `PlanValidatorTest` covers traceability for a single confirmed selector page.

**UI/UX:** Verify with accessible button names and status text. The 3D overlay must be pointer-transparent, keep controls usable, and use local geometry for each figure.
