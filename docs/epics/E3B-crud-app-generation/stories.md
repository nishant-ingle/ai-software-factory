# E3B — CRUD application generation

## Epic outcome

Generate a runnable CRUD application from the confirmed spec using the validated E2B plan and E3A test suite/API contract.

## Epic completion acceptance criterion

After all E3B stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented, following a run from workspace setup through backend and frontend generation, and point to relevant artifacts and verification evidence. Describe implemented behavior accurately; do not create this file before E3B is complete.

### E3B-S1 — Prepare isolated project workspace from template

**Story:** As the factory, each run gets an isolated, reproducible workspace based on the supported CRUD template.

**Prerequisites:** E2A-S1 and E3A-S1. **Features:** Run-specific directory; versioned template copy; Maven/JUnit, Vitest/Testing Library, and Playwright test harnesses; workspace metadata; safe cleanup policy. **Steps:** Resolve the run workspace → materialize the versioned CRUD template and test harnesses while preserving and verifying E3A test artifacts → write run metadata → make the workspace path available to implementation activities.

**Acceptance criteria:** Runs cannot write into each other's workspaces; path is derived safely from run ID; template baseline and test harnesses are reproducible and identified in workspace metadata; existing E3A test files are verified and preserved byte-for-byte; Maven, frontend, and E2E commands can discover the authored tests; failed setup is reported; workspace contains no secrets; setup never deletes workspace files and workspaces are retained for inspection.

**Unit/integration tests:** Workspace path safety; isolation across two runs; reproducible template checksum and metadata; byte-for-byte E3A test preservation; existing-path conflicts; malformed manifests; secret-bearing templates.

**UI/UX:** None directly; generated project should include clear run instructions.

### E3B-S2 — Generate backend and shared API contract

**Story:** As a user, I get a Spring Boot backend matching the validated plan.

**Implementation walkthrough:** [E3B-S2 journey](./E3B-S2-journey.md).

**Prerequisites:** E2B-S1, E3A-S1, and E3B-S1. **Features:** Backend agent profile; entity/request/service/controller code; concrete JdbcTemplate repositories; validation; deterministic Flyway migration; shared API contract consumption. **Steps:** Consume the validated plan, E2B's shared OpenAPI contract, and checksum-verified prewritten backend tests → derive the concrete repositories and versioned migration from planned entities and fields → invoke the backend agent for the remaining Java production source → validate changed paths and preserve E3A tests → run bounded Maven test/repair attempts → save source hashes and build result. E3B-S3 consumes the same contract.

**Acceptance criteria:** Backend supports all and only the planned API operations from `.factory/api-contract.json`; the backend stage verifies that the shared contract matches the validated plan and passes it unchanged to the agent; input DTOs preserve planned JSON names and validate every planned field; the factory creates a stable versioned SQL migration using the plan's closed field-type mapping, and Flyway applies it when the generated app starts; no embedded secrets; generated Maven processes do not inherit factory credential environment variables; E3A tests remain byte-for-byte unchanged; the model can write only backend production Java, and generated files stay within the assigned source and migration paths; the agent reports changed files and Maven build status with a bounded repair attempt when needed.

**Unit/integration tests:** API contract consistency and retry stability; CRUD service/API tests; validation error response; Flyway migration/context startup; unchanged E3A test hashes; agent path-boundary and secret rejection; Maven build status and bounded repair behavior.

**UI/UX:** API errors should have consistent user-readable messages for frontend consumption.

**Feedback loop:** When E4 reports a backend-owned acceptance failure, this agent receives the specific failed criterion, relevant check output, and its prior changes. It may make a bounded repair and must report what changed. E4 remains the authority that reruns checks and determines pass/fail.

### E3B-S3 — Generate React screens from the same plan

**Story:** As a user, I get React screens for the planned CRUD workflows.

**Implementation walkthrough:** [E3B-S3 journey](./E3B-S3-journey.md).

**Prerequisites:** E2B-S1, E3A-S1, E3B-S1, and E3B-S2. **Features:** Frontend agent for the planned page shell; factory-owned CRUD workspace and API client generated from the shared contract; loading/error/empty/validation states; persisted source hashes and build result. **Steps:** Verify the validated plan, shared OpenAPI contract, successful backend manifest, and unchanged E3A frontend tests → derive the API client and CRUD workspace from the plan and contract → invoke frontend agent for the app shell and planned page presentation → validate source paths, page coverage, factory-owned files, and credential guards → run frontend tests and production build with bounded repair → save the source manifest, build log, and changed-file summary.

**Acceptance criteria:** Screens cover every planned page and supported CRUD operation; the frontend API client permits only method/path pairs from the shared OpenAPI contract; collection and detail reads, create, update, and confirmed delete work through the generated UI; loading, empty, inline/server validation, and recoverable request-error states exist; forms use accessible labels and responsive layout; E3A-authored frontend tests remain byte-for-byte unchanged; model output stays within assigned production source paths and contains no embedded secrets; generated npm processes do not inherit factory credential environment variables; dependency install, Vitest, and Vite production build run with a bounded repair attempt; the stage reports changed paths and build status.

**Unit/integration tests:** Contract-derived API client mapping; CRUD scaffold and page-shell composition; component tests for list/detail/create/update/delete, validation and request recovery; unchanged test hashes; source-path and secret rejection; cached response and repair behavior; npm install, Vitest, and Vite build.

**UI/UX:** Responsive layout; accessible labels and keyboard interaction; destructive actions have a clear confirmation; forms display validation beside fields.

**Feedback loop:** When E4 reports a frontend-owned acceptance failure, this agent receives the specific failed criterion, relevant check output, and its prior changes. It may make a bounded repair and must report what changed. E4 remains the authority that reruns checks and determines pass/fail.
