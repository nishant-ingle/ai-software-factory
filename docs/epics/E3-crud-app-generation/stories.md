# E3 — CRUD application planning and generation

## Epic outcome

Generate a runnable CRUD application from the confirmed spec using one shared plan and API contract.

### E3-S1 — Create a bounded implementation plan

**Story:** As a user, I receive a plan that maps confirmed requirements to entities, API operations, pages, and acceptance criteria.

**Prerequisites:** E2-S2. **Features:** Planner profile; structured plan output; unsupported requirement reporting. **Steps:** Define plan schema → load confirmed snapshot → invoke planner → validate output → save plan as run artifact.

**Acceptance criteria:** Plan covers each requested entity/workflow; assumptions are not silently added; unsupported/blocking needs are reported; invalid output fails the stage with a useful reason; plan is available to later agents.

**Unit/integration tests:** Schema validation; requirement-to-plan traceability; missing/unsupported capability response; planner activity with stub model.

**UI/UX:** Plan can be surfaced as readable run artifact later; use plain labels and concise sections.

### E3-S2 — Prepare isolated project workspace from template

**Story:** As the factory, each run gets a clean workspace based on the supported CRUD template.

**Prerequisites:** E2-S1. **Features:** Run-specific directory; template copy; workspace metadata; safe cleanup policy. **Steps:** Define workspace root and naming → materialize template → write run metadata → make workspace path available to activities.

**Acceptance criteria:** Runs cannot write into each other's workspaces; path is derived safely from run ID; template baseline is reproducible; failed setup is reported; workspace contains no secrets.

**Unit/integration tests:** Workspace path safety; isolation across two runs; template materialization; existing-path handling.

**UI/UX:** None directly; generated project should include clear run instructions.

### E3-S3 — Generate backend and shared API contract

**Story:** As a user, I get a Spring Boot backend matching the approved plan.

**Prerequisites:** E3-S1, E3-S2, and E4-S0 test suite/API contract. **Features:** Backend agent profile; entity/repository/service/controller code; validation; migrations; API contract artifact. **Steps:** Consume approved plan, shared OpenAPI contract, and prewritten backend tests → invoke backend agent in assigned paths → validate changed paths → save result.

**Acceptance criteria:** Backend supports planned CRUD operations; generated endpoints match the shared contract; inputs are validated; no embedded secrets; agent reports changed files and build status.

**Unit/integration tests:** API contract consistency; CRUD service tests; validation tests; migration/context startup test; agent path-boundary test.

**UI/UX:** API errors should have consistent user-readable messages for frontend consumption.

**Feedback loop:** When E4 reports a backend-owned acceptance failure, this agent receives the specific failed criterion, relevant check output, and its prior changes. It may make a bounded repair and must report what changed. E4 remains the authority that reruns checks and determines pass/fail.

### E3-S4 — Generate React screens from the same plan

**Story:** As a user, I get React screens for the planned CRUD workflows.

**Prerequisites:** E3-S1, E3-S2, E3-S3, and E4-S0 test suite/API contract. **Features:** Frontend agent; list/create/edit/delete flows; API client based on contract; loading/error/empty states. **Steps:** Consume approved plan, shared OpenAPI contract, and prewritten frontend tests → invoke frontend agent in assigned paths → validate changed paths → save result.

**Acceptance criteria:** Screens cover planned CRUD operations; frontend uses shared API contract; loading, empty, validation, and error states exist; agent reports changed files and build status.

**Unit/integration tests:** Component/form tests; API client mapping; frontend build; agent path-boundary test.

**UI/UX:** Responsive layout; accessible labels and keyboard interaction; destructive actions have a clear confirmation; forms display validation beside fields.

**Feedback loop:** When E4 reports a frontend-owned acceptance failure, this agent receives the specific failed criterion, relevant check output, and its prior changes. It may make a bounded repair and must report what changed. E4 remains the authority that reruns checks and determines pass/fail.
