# E3A — CRUD application generation

## Epic outcome

Generate a runnable CRUD application from the confirmed spec using the approved E2B plan and E3B test suite/API contract.

## Epic completion acceptance criterion

After all E3A stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented, following a run from workspace setup through backend and frontend generation, and point to relevant artifacts and verification evidence. Describe implemented behavior accurately; do not create this file before E3A is complete.

### E3A-S2 — Prepare isolated project workspace from template

**Story:** As the factory, each run gets a clean workspace based on the supported CRUD template.

**Prerequisites:** E2A-S1. **Features:** Run-specific directory; template copy; workspace metadata; safe cleanup policy. **Steps:** Define workspace root and naming → materialize template → write run metadata → make workspace path available to activities.

**Acceptance criteria:** Runs cannot write into each other's workspaces; path is derived safely from run ID; template baseline is reproducible; failed setup is reported; workspace contains no secrets.

**Unit/integration tests:** Workspace path safety; isolation across two runs; template materialization; existing-path handling.

**UI/UX:** None directly; generated project should include clear run instructions.

### E3A-S3 — Generate backend and shared API contract

**Story:** As a user, I get a Spring Boot backend matching the approved plan.

**Prerequisites:** E2B-S1, E3B-S1, and E3A-S2. **Features:** Backend agent profile; entity/repository/service/controller code; validation; migrations; API contract artifact. **Steps:** Consume approved plan, shared OpenAPI contract, and prewritten backend tests → invoke backend agent in assigned paths → validate changed paths → save result.

**Acceptance criteria:** Backend supports planned CRUD operations; generated endpoints match the shared contract; inputs are validated; no embedded secrets; agent reports changed files and build status.

**Unit/integration tests:** API contract consistency; CRUD service tests; validation tests; migration/context startup test; agent path-boundary test.

**UI/UX:** API errors should have consistent user-readable messages for frontend consumption.

**Feedback loop:** When E4 reports a backend-owned acceptance failure, this agent receives the specific failed criterion, relevant check output, and its prior changes. It may make a bounded repair and must report what changed. E4 remains the authority that reruns checks and determines pass/fail.

### E3A-S4 — Generate React screens from the same plan

**Story:** As a user, I get React screens for the planned CRUD workflows.

**Prerequisites:** E2B-S1, E3B-S1, E3A-S2, and E3A-S3. **Features:** Frontend agent; list/create/edit/delete flows; API client based on contract; loading/error/empty states. **Steps:** Consume approved plan, shared OpenAPI contract, and prewritten frontend tests → invoke frontend agent in assigned paths → validate changed paths → save result.

**Acceptance criteria:** Screens cover planned CRUD operations; frontend uses shared API contract; loading, empty, validation, and error states exist; agent reports changed files and build status.

**Unit/integration tests:** Component/form tests; API client mapping; frontend build; agent path-boundary test.

**UI/UX:** Responsive layout; accessible labels and keyboard interaction; destructive actions have a clear confirmation; forms display validation beside fields.

**Feedback loop:** When E4 reports a frontend-owned acceptance failure, this agent receives the specific failed criterion, relevant check output, and its prior changes. It may make a bounded repair and must report what changed. E4 remains the authority that reruns checks and determines pass/fail.
