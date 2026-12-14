# E6 — Factory integration tests

## Outcome

E6 exercises the factory as a user would: browser requirements conversations, explicit confirmation, durable generation, generated-project quality checks, revision handoff, and finally the generated application's own primary workflow. Playwright drives Chromium against the real React UI, Spring API, Temporal service, and configured model provider. It does not mock the generation path.

## End-to-end walkthrough

Before a browser test starts, the developer starts the local Temporal development service and the Spring Boot factory API with a configured model provider. Playwright starts Vite, uses Chromium, runs one test at a time, and records video. The API and Temporal service are explicit prerequisites; the browser runner does not start them.

The first scenario starts with a book-tracking idea. While the draft is still open, the browser reloads the page. The same requirements session and transcript return. The user clarifies the app name as **Reading Shelf**, confirms the Book fields and screens, and rejects features that were never requested. After another reload, the test checks the reviewable snapshot, empty open-question list, and enabled confirmation button. It deliberately stops before confirming and verifies that no generation run exists.

The second scenario follows three confirmed versions. The user first requests a water-intake tracker. After answering questions in the chat, they confirm and start a run. They create a revision for a local garage's Vehicle manager and confirm that run, then create a second revision adding `color` and `odometerKm`. The test checks that each confirmation creates a separate session and run, waits for all three workflows and quality reports, downloads each project archive, and downloads the latest project through the visible UI.

That same test file also runs twelve separate app-creation cases across personal domains such as plant notes, recipes, pantry items, pet records, workouts, assignments, books, expenses, garden entries, albums, and volunteer rosters. Each case gathers and confirms a small domain model, waits for its real generation and quality run, and checks the downloadable project archive. These cases broaden prompt and entity-shape coverage; they do not launch each generated application in a browser.

The third scenario creates **ManuPedia** from the full confirmed search specification. The user asks for one minimal cat-breed search screen, eight `CatBreed` string fields, no login, a local catalog of 50–100 records, local matching, and at most three results. The browser resolves questions through the visible chat, sends a clarification, and edits the review fields to preserve the intended constraints before saving the draft. It checks the final snapshot and confirms it through the UI.

The factory then runs the real planning, test-authoring, backend, frontend, and quality stages. Once the API reports `COMPLETED`, the test locates the run's project under `output-projects/<run-id>`. It adds a deterministic Flyway migration containing 50 fixture breeds to that generated project, starts its Spring Boot API against a fresh in-memory H2 database, and starts its React/Vite UI on dynamically selected local ports. The API must return all 50 expected breed names before the UI is opened.

In the generated app, Chromium verifies the ManuPedia heading and the single search experience, waits for the catalog-ready status, and enters `fluffy gentle affectionate family companion`. The page must show exactly three recommendations, in order: Maine Coon, Norwegian Forest, and Siberian. The test checks that all three SVG photos load and that each card shows behavior, habitat, diet, nature, size, and speciality. It also checks that no CRUD management heading was introduced. Both generated processes are stopped in a `finally` block even if a browser assertion fails. The generated run directory remains available under `output-projects` after the test.

## Story-by-story implementation

### E6-S1 — Configure the browser integration test runner

[`frontend/package.json`](../../../frontend/package.json) provides the `test:e2e` command. [`frontend/playwright.config.js`](../../../frontend/playwright.config.js) selects Chromium, serial execution, the E2E directory, an isolated Vite server on port 5174, and video recording. `FACTORY_E2E_API_URL` configures test-side API calls and the default `VITE_API_PROXY_TARGET`; that proxy target can also be set explicitly. `FACTORY_E2E_UI_URL` selects an already-running alternate UI. The UI keeps requests same-origin through Vite's `/api` proxy. A normal test run saves artifacts under `frontend/test-results/`; the successful ManuPedia video from this run is also at `/Users/nishantingle/Desktop/software-factory-e2e-videos/ManuPedia.webm`.

### E6-S2 — Verify requirements conversation recovery and confirmation boundary

The first scenario in [`frontend/e2e/factory-journey.spec.js`](../../../frontend/e2e/factory-journey.spec.js) reloads a live draft twice. It verifies the session ID, transcript, clarified fields, empty open questions, and enabled confirmation action, then confirms no run was created prematurely.

### E6-S3 — Verify multi-revision generation and project handoff

The second scenario in [`frontend/e2e/factory-journey.spec.js`](../../../frontend/e2e/factory-journey.spec.js) confirms a water tracker, revises it into a garage app, and refines the Vehicle fields in a second revision. It checks three distinct sessions and run IDs, completed quality reports, project ZIP contents, and the final UI download.

### E6-S4 — Run a generated project through its user interface

[`frontend/e2e/manupedia.spec.js`](../../../frontend/e2e/manupedia.spec.js) reuses the factory conversation, summary-editing, confirmation, and run-polling helpers in [`frontend/e2e/support/factory-flow.js`](../../../frontend/e2e/support/factory-flow.js). [`frontend/e2e/support/generated-app.js`](../../../frontend/e2e/support/generated-app.js) resolves the run-scoped output project, allocates isolated ports, starts its backend and frontend, captures process logs, and reliably stops both. [`frontend/e2e/fixtures/manupedia-catalog.js`](../../../frontend/e2e/fixtures/manupedia-catalog.js) supplies 50 deterministic CatBreed records and writes them as a Flyway seed migration into the generated project before startup.

The scenario verifies the generated API and UI rather than treating a passing factory quality report as proof that the app itself works. Its visible assertions cover the requested search results, loaded images, and all breed details.

### E6-S5 — Exercise the animated figure selector

[`frontend/e2e/figure-selector.spec.js`](../../../frontend/e2e/figure-selector.spec.js) starts with the prompt for **Critter Parade**, a playful app with Horse, Dog, and Cat buttons. The test answers the requirement-gatherer's follow-up in the chat, reviews and edits the visible snapshot to require one page, a `SupportedFigure.name` model, a backend list containing exactly those three names, local Three.js geometry, controls that remain usable, and a Clear action. It submits only after the snapshot matches those requirements.

The test waits for the real Temporal run and generated-project quality report. Then it starts that run's Spring backend and React/Vite frontend using the shared generated-app helper. It inserts the three deterministic supported-figure records through the generated API and checks that the backend returns Horse, Dog, and Cat in that order. The project itself remains in `output-projects/<run-id>` after the test processes stop.

In Chromium, the user sees the Critter Parade heading, exactly three figure-choice buttons, and Clear; there are no text-entry fields or extra CRUD buttons. Before a choice, no canvas is mounted. The user chooses Cat and sees the full-viewport WebGL canvas. The test samples the canvas before and after a short interval and checks that its rendered frame changes, so a static canvas cannot pass. It then chooses Horse while the animation is active and verifies the updated status while the selection controls remain usable. Finally, Clear removes the canvas and restores the no-selection message. The browser also records any request to a non-local host and requires the list to stay empty, covering the no-external-assets requirement. A `finally` block stops the generated API and UI even if an assertion fails.

## Important implementation choices

- The tests use the real browser-visible controls and do not intercept model or generation requests. The provider configuration can consume credits and the suite needs a running Temporal service, factory API, Java/Maven, and Node/npm.
- Requirements gathering may paraphrase details or leave questions open. The shared helper answers open questions, checks the visible summary, sends bounded corrections when important terms are missing, saves explicit field edits, and only then confirms.
- Test-authoring reconciliation now treats an `AUTOMATED` label without a linked test as manual coverage when the plan has no executable target. It no longer retries a correctable but unsupported mapping until the workflow fails. A focused regression test covers this behavior.
- Frontend component tests are checked against their path as well as their import names. A relative import that escapes `frontend/src` is replaced with a canonical test of the planned screen, preventing Vite from failing while resolving a model-authored path such as `../App` from `frontend/src`.
- The generated app uses an isolated in-memory database for the browser run. The deterministic cat dataset is test fixture data, not a live service or web lookup. The generated UI's local ranking is repeatable and returns at most three records.
- `output-projects/<run-id>` is run-scoped and persists after the generated processes stop. The test's migration is written into that project so the tested catalog remains available with the generated app.

## Failure and recovery paths

- If a chat reply is not saved, the helper reports the UI error and retries the same reply a bounded number of times. If the summary still omits required terms after correction turns, the test fails before confirmation.
- If generation reaches `FAILED`, the polling helper includes the run ID, failed stage, and stage error summary. It also times out with the run ID if no terminal state is reached before the deadline.
- If a generated API or Vite process exits, the launcher includes its captured log tail. The test's `finally` cleanup stops any generated processes that did start.
- Playwright retains a video for successful runs and trace/screenshot diagnostics on failure. API and Temporal startup problems remain setup failures because Playwright does not own those services.

## Verification trail

- `cd backend && mvn -B -Dtest=TestAuthoringAgentTest clean test` — **passed: 29 tests**, including regression coverage for a relative App import that escapes `frontend/src`.
- `FACTORY_E2E_API_URL=http://127.0.0.1:8081 npm --prefix frontend run test:e2e -- --grep ManuPedia --reporter=list --output=/tmp/manupedia-e2e-fix-2` — **passed: 1 Playwright test** in about 2 minutes. Playwright started an isolated Vite proxy on port 5174 and used an isolated API database on port 8081.
- ManuPedia factory run [`65de5b48-b110-4d5b-be1a-70e8d5a6bd8e`](../../../output-projects/65de5b48-b110-4d5b-be1a-70e8d5a6bd8e/.factory/quality-report.json) completed with all required quality checks passing: backend tests (2), frontend tests (7), and backend/frontend integration smoke. Its validated plan is [`plan.json`](../../../output-projects/65de5b48-b110-4d5b-be1a-70e8d5a6bd8e/.factory/plan.json).
- The E2E then launched that generated project's API and UI, verified exactly 50 records through `GET /api/cat-breeds`, and passed the top-three, image-load, detail-field, and one-search-screen assertions in Chromium.
- The recorded successful browser video is `/Users/nishantingle/Desktop/software-factory-e2e-videos/ManuPedia.webm`.
- `FACTORY_E2E_API_URL=http://127.0.0.1:8082 npm run test:e2e -- --grep 'Critter Parade' --reporter=list` — **passed: 1 Playwright test** in about 2.7 minutes. The test used the real factory UI/API/Temporal/model path and launched the generated project after its quality report completed.
- Figure selector factory run [`8ee6290d-4d36-4d4c-b000-12b1586f14c4`](../../../output-projects/8ee6290d-4d36-4d4c-b000-12b1586f14c4/.factory/quality-report.json) completed successfully. The generated quality report records two passing backend tests, eight passing frontend tests, and a passing backend/frontend integration smoke; the validated requirements and API are in [`plan.json`](../../../output-projects/8ee6290d-4d36-4d4c-b000-12b1586f14c4/.factory/plan.json).
- Chromium verified the generated `GET /api/supported-figures` returns Horse, Dog, and Cat; its rendered WebGL frame changed, another figure could be selected while moving, Clear removed the canvas, and the test observed no non-local requests. The browser recording is [`Figure-Wanderer.webm`](/Users/nishantingle/Desktop/software-factory-e2e-videos/Figure-Wanderer.webm).

## Handoff and limits

E6 now covers draft recovery, multiple confirmed revisions, project download, and two generated apps' primary user flows. It depends on E1–E5 and complements generated-project quality checks. The ManuPedia catalog and Critter Parade choices are deterministic E2E fixtures added to their run-scoped projects after the factory quality stage, so Chromium verifies each generated app against known backend data. The matching in ManuPedia is local text/phrase overlap, not a semantic search service. The suite currently uses scripted scenarios and Chromium, and it does not start the factory API or Temporal service itself.
