# E2B — Planning and API contract

## Epic outcome

Turn an explicitly confirmed requirements snapshot into a validated, traceable implementation plan and shared API contract for test authoring and implementation.

## Epic completion acceptance criterion

After all E2B stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented, from the confirmed snapshot through the validated plan and API contract, and point to relevant artifacts and verification evidence. Describe implemented behavior accurately; do not create this file before E2B is complete.

### E2B-S1 — Create a bounded implementation plan

**Story:** As a user, I receive a plan that maps confirmed requirements to entities, API operations, pages, and acceptance criteria.

**Prerequisites:** E2A-S1 created a run from a confirmed E1 snapshot. **Features:** Planner profile; structured plan output; unsupported requirement reporting. **Steps:** Define plan schema → load confirmed snapshot → invoke planner → validate output → save plan as a run artifact.

**Acceptance criteria:** Versioned plan schema preserves the confirmed app name, purpose, entities, fields, and assumptions; every confirmed entity, feature, and requested screen traces to the plan; assumptions are not silently added; unsupported/blocking needs are reported; invalid output fails the stage with a useful reason; validated `.factory/plan.json` is available in the run workspace to E3A test authoring and E3B implementation agents. Provider outages are retryable through E2A activity retries, while invalid planner output fails without retrying the same response.

**Unit/integration tests:** Schema validation; requirement-to-plan traceability; missing/unsupported capability response; planner activity with stub model.

**UI/UX:** Plan can be surfaced as a readable run artifact later; use plain labels and concise sections.
