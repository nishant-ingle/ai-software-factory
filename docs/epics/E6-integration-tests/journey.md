# E6 — Factory integration test journey

## Outcome

E6 adds two Playwright journeys that exercise the factory through a real browser. One checks that a requirements draft can be resumed and clarified after reload. The other creates three confirmed revisions, waits for their Temporal workflows and quality checks to finish, inspects each project archive, and downloads the final project through the UI.

## End-to-end walkthrough

The developer first starts a local Temporal development service and the Spring Boot factory API, configured with a model provider and an isolated database/workspace for the test run. Playwright starts the Vite UI from its `webServer` configuration, or reuses an existing UI server outside CI. The tests run serially in headless Chromium.

In the first scenario, the browser submits a book-tracking idea to the requirement-gatherer. After the first assistant response, the test reloads the page and checks that the original session, prompt, and chat transcript return. It sends a clarification that names the app Reading Shelf, defines its screens and sorting behavior, and rejects optional features. The structured draft must retain the Book fields and key screens, the open-question list must be empty, and the explicit confirmation button must be enabled. A second reload verifies that this clarified state remains. The test stops before pressing confirm and asserts that no run ID was created.

In the second scenario, the user begins with a water-intake tracker prompt. The test answers any open questions through the visible chat and confirms the requirements, starting the first run. It then creates a revision and changes the idea to Garage Manager, with Vehicle CRUD and the specified fields. A second revision adds `color` and `odometerKm`. Each confirmed revision receives a new requirements session and run ID.

The test polls the run API until all three workflows reach COMPLETED. It requires a completed quality report and available ZIP for each run, downloads each archive, and checks for `README.md`, `backend/pom.xml`, and `frontend/package.json`. Finally, it reloads the UI, checks that the latest run is complete, and downloads the final archive using the visible download link. A failed workflow ends the test with its run ID, failed stage, and stage error summary.

## Story-by-story implementation

### E6-S1 — Configure the browser integration test runner

[`frontend/package.json`](../../../frontend/package.json) adds the `test:e2e` script and Playwright dependency. [`frontend/playwright.config.js`](../../../frontend/playwright.config.js) selects Chromium, serial execution, the `frontend/e2e` test directory, and a Vite web server. `FACTORY_E2E_API_URL` selects the API endpoint used by test-side requests; `VITE_API_URL` selects the API endpoint used by the browser UI. The UI base URL can be set with `FACTORY_E2E_UI_URL` when an alternate UI server is already available. Playwright records a trace, screenshot, and video on failure. The runner starts or reuses Vite at its default address, but the API and Temporal service must already be running.

### E6-S2 — Verify requirements conversation recovery and confirmation boundary

The first scenario in [`frontend/e2e/factory-journey.spec.js`](../../../frontend/e2e/factory-journey.spec.js) submits a book-tracking prompt, reloads during the draft conversation, sends a clarification, and reloads again. It checks the preserved local session identifier, transcript, app name, structured requirements, empty open-question field, and enabled confirmation action. It also checks that no factory run has been stored before the user confirms.

### E6-S3 — Verify multi-revision generation and project handoff

The second scenario drives the same accessible chat and confirmation controls for three requirements versions: water tracking, garage management, and a refined garage model. Each submission is confirmed separately and must produce a unique session and run. The test checks completed quality reports, downloads and inspects all three run-scoped archives, then verifies that the final project can be downloaded from the run UI. This supplies browser-level evidence for the multi-revision handoff described by [E5-S5](../E5-dashboard-and-handoff/stories.md).

## Important implementation choices

- The Playwright scenarios use real UI, API, Temporal, and model requests; they do not stub the generation pipeline. The multi-revision journey therefore verifies the interactions between requirement gathering, confirmation, orchestration, generated-project quality checks, and artifact packaging.
- Tests run serially because they share the configured factory services and perform real model-backed generation. The three-run journey verifies that revisions create independent requirement sessions, workflow IDs, and project archives.
- The test suite starts only the Vite UI. An operator must start Temporal and the factory API and configure their model provider before running the suite. `FACTORY_E2E_API_URL` selects the test-side API endpoint, `VITE_API_URL` selects the browser UI's API endpoint, and `FACTORY_E2E_UI_URL` selects an already available alternate UI address.
- The requirements recovery scenario deliberately ends before confirmation. This checks the generation boundary independently of the long-running generation journey.
- The multi-revision scenario checks both the API's per-run result and the user-facing final download, making an API-only success insufficient to pass the handoff portion.

## Failure and recovery paths

- If the requirements conversation cannot start or a reply cannot be saved, the browser test surfaces the UI alert and fails with the visible error instead of proceeding as if the draft were updated.
- If a run reaches FAILED, the polling helper reports its run ID, current stage, and failed-stage summary so the failing workflow is identifiable.
- If a workflow does not reach a terminal state before the test deadline, the test reports the affected run IDs as a timeout.
- Failed browser runs retain Playwright traces, screenshots, and video for inspection. API and Temporal startup failures remain environment/setup failures because those services are not launched by Playwright.

## Verification trail

- `FACTORY_E2E_API_URL=http://127.0.0.1:8080 npm --prefix frontend run test:e2e -- --workers=1` — **passed: 2 tests**, including the requirements reload scenario and the three-run revision journey. The run took about 3.5 minutes with the local API, Temporal development server, isolated test database/workspace, and configured OpenAI provider.
- The test code is in [`factory-journey.spec.js`](../../../frontend/e2e/factory-journey.spec.js); runner settings are in [`playwright.config.js`](../../../frontend/playwright.config.js).

## Handoff and limits

E6 provides browser-level regression evidence for the requirements confirmation and project handoff flow. It depends on E1–E5 behavior and complements E4's generated-app quality checks; it does not replace those checks. The current suite uses two scripted scenarios and Chromium. It does not fuzz arbitrary prompts, cover multiple browser engines, or automatically start Temporal and the Spring API. The generation journey uses a live configured model and can consume provider credits and local build resources.
