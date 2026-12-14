# E3A — Test authoring

## Epic outcome

Create an acceptance-mapped test suite from the validated E2B plan and API contract before E3B implementation begins.

## Epic completion acceptance criterion

After all E3A stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented, showing how the validated plan and contract become tests before implementation, and point to relevant test artifacts and verification evidence. Describe implemented behavior accurately; do not create this file before E3A is complete.

### E3A-S1 — Author tests before implementation (TDD)

**Story:** As the factory, I can turn the validated plan, API contract, and acceptance criteria into tests before implementation starts.

**Prerequisites:** E2B-S1. **Features:** Test plan; backend unit tests and contract-derived integration tests; frontend component/API tests; contract and end-to-end scenarios; criteria-to-test mapping. **Steps:** Read validated plan and contract → identify verifiable criteria → create agent-authored unit/frontend/browser tests and deterministic backend integration tests → validate manifest and paths → mark test-authoring stage complete.

**Acceptance criteria:** Tests are created before E3B implementation activities start; each plan criterion maps to one or more test files or is explicitly marked manual with a reason; every planned API route has a factory-generated Spring Boot/MockMvc integration test and a separate frontend API test; each planned page has a frontend component test; API operations have an end-to-end scenario; agent saves a criteria-to-tests manifest and reports files plus expected initial RED status before code exists; implementation agents preserve the tests byte-for-byte.

**Unit/integration tests:** Criteria-to-test trace completeness; valid test manifest; path-boundary enforcement; deterministic backend CRUD test generation from the plan; deterministic generation from stubbed tester output; workflow ordering proves E3A completes before E3B-S2/E3B-S3.

**UI/UX:** No direct user screen required; test plan and criteria mapping are available as run artifacts.
