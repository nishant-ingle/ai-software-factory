# E2B — Planning and API contract

## Epic outcome

Turn an explicitly confirmed requirements snapshot into a validated, traceable implementation plan and shared API contract for test authoring and implementation.

## Epic completion acceptance criterion

After all E2B stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented, from the confirmed snapshot through the validated plan and API contract, and point to relevant artifacts and verification evidence. Describe implemented behavior accurately; do not create this file before E2B is complete.

### E2B-S1 — Create a bounded implementation plan

**Story:** As a user, I receive a plan that maps confirmed requirements to entities, API operations, pages, and acceptance criteria.

**Prerequisites:** E2A-S1 created a run from a confirmed E1 snapshot. **Features:** Planner profile; structured plan output; unsupported requirement reporting; deterministic OpenAPI contract. **Steps:** Define plan schema → load confirmed snapshot → invoke planner → validate output → derive `.factory/api-contract.json` from the validated plan → save both run artifacts.

**Acceptance criteria:** Versioned plan schema preserves the confirmed app name, purpose, explicitly provided entities, fields, and assumptions; when no entity is provided, or an entity is named without fields, the planner infers the smallest CRUD model directly supported by confirmed purpose, features, and screens, with source references, while the validator rejects ungrounded inferred entities and fields; explicitly provided fields remain unchanged; read-only search and top-three relevance ranking over locally loaded confirmed catalog records are supported through the collection GET and search page, with no custom search API route or external lookup; when the confirmed requirements specify exactly one search screen, the plan contains exactly one page and presents result details on that page rather than adding unrequested detail or management pages; every confirmed entity, feature, and requested screen traces to the plan; confirmed field types must be supported by the generated CRUD template, with count/counter/quantity normalized to integers; assumptions are not silently added; unsupported/blocking needs are reported; invalid output receives one corrective model pass before the stage fails with a useful reason; if a confirmed screen is already mapped to a planned page but lacks an acceptance criterion, the runtime adds a deterministic criterion that includes the exact confirmed screen text and links it to that page (it does not invent a page or override an unsupported report); validated `.factory/plan.json` and deterministic `.factory/api-contract.json` are available in the run workspace to E3A test authoring and E3B implementation agents; the contract exactly reflects planned paths, methods, schemas, and trace IDs; each entity includes one collection GET/POST pair and matching item GET/PUT/DELETE routes in the supported CRUD route shape so E3B and E4 can consume the plan end to end. Provider outages are retryable through E2A activity retries.

**Unit/integration tests:** Schema validation; requirement-to-plan traceability; missing/unsupported capability response; planner activity with stub model.

**UI/UX:** Plan can be surfaced as a readable run artifact later; use plain labels and concise sections.
