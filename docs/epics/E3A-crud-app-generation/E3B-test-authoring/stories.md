# E3B — Test authoring

## Epic outcome

Create an acceptance-mapped test suite from the approved E2B plan and API contract before E3A implementation begins.

## Epic completion acceptance criterion

After all E3B stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented, showing how the approved plan and contract become tests before implementation, and point to relevant test artifacts and verification evidence. Describe implemented behavior accurately; do not create this file before E3B is complete.

### E3B-S1 — Author tests before implementation (TDD)

**Story:** As the factory, I can turn the approved plan, API contract, and acceptance criteria into tests before implementation starts.

**Prerequisites:** E2B-S1. **Features:** Test plan; backend unit/integration tests; frontend component/API tests; contract and end-to-end scenarios; criteria-to-test mapping. **Steps:** Read approved plan and contract → identify verifiable criteria → create test files in the run workspace → validate manifest and paths → mark test-authoring stage complete.

**Acceptance criteria:** Tests are created before E3A implementation activities start; each required criterion maps to tests or is explicitly marked manual/unautomated; backend and frontend tests target the agreed API contract; agent reports files and expected initial red/failing status before code exists; implementation agents preserve the tests.

**Unit/integration tests:** Criteria-to-test trace completeness; valid test manifest; path-boundary enforcement; deterministic generation from stubbed output; workflow ordering proves E3B completes before E3A-S3/E3A-S4.

**UI/UX:** No direct user screen required; test plan and criteria mapping are available as run artifacts.
