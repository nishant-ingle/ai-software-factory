# E9 — Generated-app E2E verification

## Epic outcome

Every generated app carries executable Playwright journeys for its confirmed, user-visible features. The factory starts that app with isolated local ports and database state, runs its browser tests after backend and frontend implementation, stores the report and failure artifacts in the app workspace, and routes code failures back through E4's bounded developer repair loop. The factory reports success only after those journeys pass.

E9 builds on E3A's test-authoring contract and E4's repair loop. Runtime execution is part of QUALITY after both implementation agents finish; it does not add a competing workflow stage. E2E infrastructure failures are reported as setup failures and are not misdiagnosed as application defects.

## Epic completion acceptance criteria

For every run with user-visible features, the generated project contains Playwright E2E tests linked to the confirmed acceptance criteria. The suite covers each feature's realistic happy path, relevant negative behavior, and at least one complex happy journey combining related user actions or data. After backend and frontend generation, the factory installs the generated project's locked Playwright dependencies, starts the generated backend and frontend on isolated ports, and runs the tests in a real browser against the generated app and its own database. Reports, traces, and failure videos are saved under `.factory/app-e2e-results/`. An application failure is routed to backend-dev or frontend-dev based on retained test and service evidence; E4 applies its bounded repair limit and reruns the full quality suite after each repair. Missing browser/runtime prerequisites or ambiguous ownership fail visibly and never produce a COMPLETED run. The user's confirmed requirements and snapshots remain unchanged.

### E9-S1 — Author feature journeys before implementation

**Status:** Complete.

**Story:** As a user, I want the factory's test plan to describe real browser behavior for every feature so implementation has concrete end-to-end acceptance checks.

**Prerequisites:** E2B validated plan and API contract; E3A test-authoring. **Features:** Playwright cases derived from confirmed criteria; feature-linked happy, negative, and complex happy paths; concrete browser assertions; tests exist before implementation.

**Desired steps:** Read the confirmed plan, screens, entities, API operations, and acceptance criteria → author plan-derived Playwright cases in the generated project's `e2e/` directory → link each case to exact criterion IDs → validate paths, test bodies, and criterion traceability → replace model-authored browser assumptions with the stable journeys supported by the generated app scaffold → preserve the validated suite through workspace setup and implementation.

**Acceptance criteria:** Every user-visible feature has a browser-level happy-path case; each feature has applicable negative-path coverage for invalid/missing/duplicate/boundary input or an explicitly justified alternative; the suite includes a complex happy path that combines related actions or data; every case links to valid confirmed criterion IDs; tests exercise the rendered app and its real backend rather than mocks; test authoring runs before backend/frontend implementation and preserves the expected RED state. Browser journeys for supported app shapes are derived from the validated plan and shared scaffold, so sample names, off-plan routes, or model-authored selectors cannot silently add brittle assertions. Every planned backend API operation also has an executable integration check; read-only search and selector apps declare only their collection GET, use valid feature-specific fixtures, and assert the confirmed preloaded data.

**Unit/integration tests:** Manifest validation rejects missing/invalid criterion links and empty Playwright cases; a multi-feature fixture includes all three journey categories; contract-test fixtures cover every planned API method/path for CRUD, catalog search, and selectors; read-only plans contain only collection GET and CRUD plans retain their full operation set; a negative constraint such as “no search” does not classify a CRUD app as a search app; tests are written before implementation and survive template materialization byte-for-byte.

**UI/UX:** These tests are factory-owned implementation evidence and do not add controls or technical details to the generated app's user interface.

### E9-S2 — Execute generated-app browser tests in isolation

**Status:** Complete.

**Story:** As a factory run, I verify the delivered frontend and backend together in a browser using the same feature journeys authored for this app.

**Prerequisites:** E9-S1, E3B backend/frontend implementation. **Features:** Per-run free ports; isolated H2 database; clean child-process environment; Playwright execution; bounded runtime and output; retained report, trace, screenshot, and video evidence.

**Desired steps:** Validate the generated `e2e/` suite and lockfile → allocate separate backend/frontend ports → prevent reuse of factory servers and remove inherited secrets → start the generated app pair → run Playwright Chromium journeys → stop only child processes started for this check → persist structured results and useful failure artifacts.

**Acceptance criteria:** The runner tests the generated project's own servers and database, never a factory server on a shared default port; concurrent factory runs use distinct ports and isolated data; setup and browser-install failures are identified as infrastructure failures; a timeout terminates all child processes; logs are bounded and secrets are removed; reports and failure artifacts stay inside `.factory/app-e2e-results/`; a missing suite or invalid report cannot be treated as a pass.

**Unit/integration tests:** Dynamic ports and generated API proxy target; no server reuse; process cleanup on pass/failure/timeout; bounded logs; missing browser classified as infrastructure; artifacts remain workspace-relative; an E2E smoke journey reaches the generated app and exercises a persisted backend operation.

**UI/UX:** The run dashboard shows a distinct generated-app browser verification check and links to the resulting evidence without exposing raw process logs by default.

### E9-S3 — Repair application failures and verify again

**Status:** Complete.

**Story:** As the user, I want the factory to fix implementation defects found by the real app journeys before it reports completion.

**Prerequisites:** E9-S1/S2, E4-S3 quality feedback loop. **Features:** Ownership classification; backend/frontend repair routing; complete suite rerun after changes; bounded attempts; retained defect evidence.

**Desired steps:** Inspect failed browser case, criterion IDs, frontend console/network events, backend log, and API responses → distinguish backend behavior, frontend behavior, and infrastructure/setup errors → route an application defect to the owning E3B agent with exact failure evidence → rerun backend/frontend checks, integration, and the complete generated-app E2E suite → complete only when all required checks pass or report a clear terminal failure when the repair limit is reached.

**Acceptance criteria:** Backend data, migration, API, or server failures route to backend-dev; rendering, interaction, accessibility, or browser assertion failures route to frontend-dev; uncertain/infrastructure failures are never silently accepted or blamed on a developer; every repair attempt and its failed criterion are persisted; the full generated-app suite is rerun after every repair; success is impossible while an authored E2E test fails; exhausted repairs yield FAILED with the test report and artifacts retained.

**Unit/integration tests:** Deterministic owner classification for backend errors, browser assertions, and infrastructure failures; an empty preloaded selector/catalog response routes to backend-dev; workflow repair and full rerun; repair limit; completed run requires E2E pass; persisted evidence survives failed runs.

**UI/UX:** Show the failed journey and the current repair/check status in plain language. Keep stack traces and long logs in downloadable or expandable diagnostics.
