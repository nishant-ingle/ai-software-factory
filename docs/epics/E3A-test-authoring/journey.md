# E3A journey — Tests before implementation

E3A turns E2B's validated plan into a test suite and a criteria-to-tests manifest before E3B starts generating application code. The tester authors tests against the plan's REST operations and UI pages, records which acceptance criteria are automated or manual, and saves the files in the individual run workspace.

## End-to-end walkthrough

After E2B completes, the run workspace contains `.factory/plan.json`. Temporal advances to `TEST_AUTHORING` before either implementation stage. `GenerationActivitiesImpl` selects `TestAuthoringStageHandler` and passes it the run's workspace.

The handler requires the E2B plan artifact and refuses to work from a draft or an absent plan. `TestAuthoringAgent` loads the shared repository instructions and `agents/tester/AGENTS.md`, then sends the validated plan and API operations to the configured model. The tester is instructed to preserve acceptance criteria, write tests only, mark each criterion automated or manual with a reason, and label new tests with expected initial status `RED`.

The model returns a structured manifest for unit, frontend, and browser tests. The factory derives backend integration tests directly from the validated API plan using Spring Boot and MockMvc, so each exact method/path is exercised with plan-shaped request data. Before writing any files, E3A validates that every plan criterion is accounted for, automated criteria link to tests, manual criteria include a reason, every API operation has backend integration and frontend API coverage, every page has a frontend component test, and plans with API operations include an end-to-end scenario. It rejects unplanned routes, unknown criteria/pages, unsupported test kinds, paths outside the test directories, and oversized output.

For a book-tracking plan, the generated workspace includes a factory-derived Java API integration test under `backend/src/test/java/`, frontend API and component tests under `frontend/src/`, and a browser journey under `e2e/`. E3A writes those files without touching application source. It then writes `.factory/test-manifest.json`, which maps criterion IDs to file paths, expected RED status, and SHA-256 digests. The stage result reports the paths and the manifest location. No test command runs at this point because E3B implementation has not created the project code or its test harness yet.

When Temporal retries after a partial filesystem failure, E3A reuses its validated response cache at `.factory/test-authoring-response.json` instead of asking the model for a different suite. Identical files are safe to reuse; a pre-existing different file causes a conflict and is left unchanged. E3B's workspace story requires its template setup to preserve these files and provide Maven/JUnit, Vitest/Testing Library, and Playwright harnesses for the later implementation and quality stages.

## Story-by-story implementation

### E3A-S1 — Author tests before implementation (TDD)

[`TestAuthoringStageHandler`](../../../backend/src/main/java/dev/softwarefactory/testing/TestAuthoringStageHandler.java) registers for E2A's `TEST_AUTHORING` stage. It reads only `.factory/plan.json`, calls [`TestAuthoringAgent`](../../../backend/src/main/java/dev/softwarefactory/testing/TestAuthoringAgent.java), materializes validated files, and writes the manifest. The model access goes through the shared [`AgentModel`](../../../backend/src/main/java/dev/softwarefactory/agents/AgentModel.java) boundary; [`AgentProfileLoader`](../../../backend/src/main/java/dev/softwarefactory/agents/AgentProfileLoader.java) loads both shared instructions and the tester role profile.

The suite format is explicit in [`TestAuthoringManifest`](../../../backend/src/main/java/dev/softwarefactory/testing/TestAuthoringManifest.java). Each criterion is either `AUTOMATED` or `MANUAL`; test files declare their kind, criterion IDs, page names, API checks, source, and expected initial status. The validator ties those declarations back to the E2B plan before permitting any writes. Test paths are confined to Java test sources, frontend test sources, and the E2B test harness's `e2e/` directory.

E2A's `GenerationWorkflowImpl` runs `TEST_AUTHORING` before E3B's `WORKSPACE_SETUP`, `BACKEND`, and `FRONTEND` stages. E3B workspace setup verifies the recorded file hashes and preserves the authored suite when it installs the project template; E4 executes the suite after implementation.

## Important implementation choices

- E3A depends on the validated plan artifact rather than re-reading mutable requirements or issuing new requirements questions.
- Tests and implementation remain separate roles. The authoring agent cannot write outside test directories; E3B stories require preserving test files, and implementation profiles prohibit changing tests to hide failures.
- The manifest preserves criteria disposition, test paths, expected RED status, and file hashes so E3B/E4 can check that tests remain intact and associate findings with plan criteria.
- The authoring response cache makes filesystem retries deterministic. A retry revalidates the cached suite and completes any missing files rather than generating a conflicting replacement suite.
- The factory records expected initial RED status; it does not claim that a test was run or failed before code and the test runner exist.

## Failure and recovery paths

- Missing or malformed `.factory/plan.json` stops E3A with a non-retryable stage error.
- Provider/network failures use E2A's bounded activity retry policy. Invalid JSON, incomplete criteria coverage, invalid API/page references, unsafe paths, and malformed test suites fail without retrying the same response.
- If a test path already contains identical content, the handler treats it as an idempotent retry. If the file contains different content, E3A reports a conflict and preserves the existing file.
- Writes use temporary files and atomic replacement where supported. The manifest is preflighted before test files are written; write failures keep the stage failed rather than reporting completion.
- A criterion that cannot be automated remains visible in the manifest as `MANUAL` with its reason; it is not silently omitted or falsely counted as tested.

## Verification trail

- `cd backend && mvn -o test -q` — **45 backend tests passed**, with zero failures, errors, or skips. This includes the E2A workflow-order, retry, and replay checks and the E3A authoring/handler tests.
- E3A-specific tests: [`TestAuthoringAgentTest`](../../../backend/src/test/java/dev/softwarefactory/testing/TestAuthoringAgentTest.java) covers instruction loading, plan input, criteria completeness, endpoint validation, and required coverage types. [`TestAuthoringStageHandlerTest`](../../../backend/src/test/java/dev/softwarefactory/testing/TestAuthoringStageHandlerTest.java) covers artifact creation, manifest hashes, retries from cache, missing plans, unsafe paths, and conflict preservation.
- The suite-generation tests use fixed stub model output; no live provider call was made. E3A records expected RED status but does not execute generated test files.
- `cd frontend && npm run build` — Vite 7.3.0 production build passed; E3A does not change the factory UI.
- `git diff --check` — passed.

## Handoff and limits

E3A registers the `TEST_AUTHORING` handler and writes source files plus `.factory/test-manifest.json` into each run's workspace before E3B's workspace setup, backend, and frontend stages. It reads both `.factory/plan.json` and E2B's `.factory/api-contract.json`; API tests must use the exact methods and paths from that shared OpenAPI contract. E3B-S1 verifies and preserves the authored files while materializing its template; E4 runs them only after implementation. E3A does not implement application code or claim that the authored tests pass. The current workflow registers both E3B implementation handlers and E4 quality checks, completing the test-first path through verification.
