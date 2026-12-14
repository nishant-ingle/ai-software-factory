# E6 — Factory integration tests

## Epic outcome

Provide repeatable browser-driven integration coverage for the factory's most important user journeys. The suite uses the real React UI, Spring API, Temporal workflow service, and configured requirements/planning/code-generation provider to verify requirements persistence, explicit confirmation, multiple revisions, generated project quality, and project handoff.

## Epic completion acceptance criterion

After all E6 stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). The journey must walk through the browser test setup and each user scenario, describe the real services involved, and link to the test and configuration files plus the verification results. State external prerequisites and limitations accurately; do not imply that Playwright starts the API or Temporal service when it does not.

### E6-S1 — Configure the browser integration test runner

**Story:** As a developer, I can run repeatable browser integration tests against the local factory stack.

**Prerequisites:** E1–E5 implemented. **Features:** Playwright Chromium runner; Vite test web server; API/UI URL configuration; failure traces, screenshots, and video. **Steps:** Add Playwright dependency and command → configure the E2E directory and Chromium project → start or reuse Vite → accept configurable API/UI addresses → retain diagnostics on failure.

**Acceptance criteria:** `npm --prefix frontend run test:e2e` discovers the browser suite; Playwright starts Vite when needed; `FACTORY_E2E_API_URL` configures API requests made by the test and `VITE_API_URL` configures API requests made by the UI; `FACTORY_E2E_UI_URL` can select an already available alternate UI address; tests use Chromium and run serially; failures retain a trace, screenshot, and video; API and Temporal remain explicit external prerequisites.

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

**Unit/integration tests:** The Playwright scenario `user creates a water app, revises it into a garage app, then refines it again` exercises the full journey. Set `FACTORY_E2E_API_URL` for test API requests; set `VITE_API_URL` for API calls made from the browser. `FACTORY_E2E_UI_URL` can select an already available alternate UI address.

**UI/UX:** The test follows the user's requirements chat, explicit confirmation, revision, progress, quality, and download path. It verifies project handoff through the visible UI as well as each run's API/archive result.
