# E3B-S1 Journey — Prepare an isolated project workspace

## Outcome

Each generation run now gets a reproducible Spring Boot and React CRUD baseline in its own local workspace. The setup stage checks E3A's authored tests against their manifest, installs the template without replacing any files, and records the exact template identity and preserved test hashes. Workspaces stay on disk for inspection; setup does not clean or delete them.

## End-to-end walkthrough

After E2B has saved `.factory/plan.json`, E3A writes its test sources and `.factory/test-manifest.json` into the run's workspace. The workflow then reaches `WORKSPACE_SETUP` before it asks either developer agent to write application code. The run ID continues to select one direct child workspace under the configured workspace root, as implemented by [`RunWorkspaceService`](../../../backend/src/main/java/dev/softwarefactory/runs/RunWorkspaceService.java).

The [`WorkspaceSetupStageHandler`](../../../backend/src/main/java/dev/softwarefactory/runs/WorkspaceSetupStageHandler.java) starts by resolving the workspace to a real directory and loading the configured template root (default `../templates/crud-app`). It reads `template.json`, accepts only the supported `spring-boot-react-crud` project type and a version in `major.minor.patch` form, then sorts and hashes the template files in path order. Build output, dependency caches, and VCS metadata are not copied.

Before writing the template, the handler reads E3A's persisted manifest. For every listed test it checks that the relative path is safe, the file is a regular non-symlink file, and the SHA-256 hash matches. It also checks the template contents and names for common secret formats. Then it preflights every template destination and existing workspace metadata. A differing existing file, unsafe path, changed authored test, or conflicting metadata stops the stage before template files are copied.

With preflight complete, setup writes only files that are not already present. Existing identical template files remain untouched, and E3A test files are left byte-for-byte as authored. Writes use temporary files and atomic moves. The handler then creates `.factory/workspace.json` with the run ID, template version and type, deterministic template checksum, file count, preparation time, and the path/hash pair for every preserved E3A test. A retried activity can verify and reuse that metadata rather than generating a different workspace identity.

The copied baseline includes a Maven/JUnit backend with a health endpoint, a React/Vite frontend with Vitest and Testing Library, and Playwright's browser-test configuration. The authored-test paths used by E3A are included in each tool's normal discovery locations: Maven's `backend/src/test/java`, Vitest's `frontend/src`, and Playwright's `e2e`. The implementation agents receive the same run workspace through the existing stage activity boundary.

## Story-by-story implementation

### E3B-S1 — Prepare isolated project workspace from template

The stage is registered as `Stage.WORKSPACE_SETUP` and implemented by `WorkspaceSetupStageHandler`. Its template lives in [`templates/crud-app`](../../../templates/crud-app/README.md), with pinned Maven and npm dependency versions, lockfiles, runnable frontend and backend harnesses, and a sample Playwright health check. `FACTORY_TEMPLATE_ROOT` can point the factory at another compatible template.

The stage was inserted between `TEST_AUTHORING` and `BACKEND` in [`GenerationWorkflowImpl`](../../../backend/src/main/java/dev/softwarefactory/runs/GenerationWorkflowImpl.java). A Temporal `getVersion` marker preserves replay for histories created before this stage existed; new histories run workspace setup once before backend generation. The persisted stage order and API view include the new stage.

The six story tests exercise template materialization, stable metadata on activity retry, independent copies for two run workspaces, exact preservation of E3A test and manifest bytes, missing/malformed/tampered manifests, traversal paths, secret-bearing template files, and file or parent-directory conflicts. See [`WorkspaceSetupStageHandlerTest`](../../../backend/src/test/java/dev/softwarefactory/runs/WorkspaceSetupStageHandlerTest.java) and the [workflow ordering/replay tests](../../../backend/src/test/java/dev/softwarefactory/runs/GenerationWorkflowTest.java).

## Important implementation choices

- E3A intentionally runs first, so the workspace is not empty when E3B-S1 starts. The stage overlays a known template into that run-specific directory and refuses to replace conflicting content.
- The handler validates every authored file against the SHA-256 captured by E3A. It never trusts a path from the test manifest until it has checked that the path stays inside the workspace and crosses no symlink.
- The template checksum is computed from sorted relative paths and file bytes, so two runs using the same template version can be compared reproducibly. The template's version alone is not treated as sufficient identity.
- Existing identical files make an activity retry idempotent. A mismatch fails visibly instead of silently clobbering user or agent output.
- Cleanup is deliberately absent. A successful or failed setup leaves its run directory available for inspection; this stage never recursively deletes files.
- The workflow uses Temporal versioning for this new command so in-flight histories from before E3B-S1 can replay with their original stage sequence.

## Failure and recovery paths

Missing or malformed E3A metadata, changed test contents, traversal attempts, symlinks, secret-bearing template content, and conflicting destinations produce non-retryable stage failures with a concise failure type. A filesystem write failure is retryable under E2A's bounded activity retry policy. If a retry follows a partial copy, identical files are retained and only missing files are written; metadata is published only after template copying succeeds.

If the existing workspace metadata belongs to another run or a different template checksum, setup stops before copying. The workspace remains on disk so the operator can inspect or remove that run directory manually. No cleanup job is part of E3B-S1.

## Verification trail

- `mvn -o test` in `backend/`: **51 tests passed**, including six workspace setup tests, run-stage ordering, Temporal replay, and API stage-count checks.
- `mvn -o -f backend/pom.xml test` in the CRUD template: **1 test passed** for its standalone MockMvc health endpoint harness.
- `npm ci --offline` in both the template root and `frontend/`: completed from the checked-in lockfiles with no reported vulnerabilities.
- `npm run test:run` and `npm run build` in the template frontend: the Testing Library harness passed and the Vite production build succeeded.
- In an isolated copy with representative E3A-style test files, Maven found and passed both the template health test and an authored backend test; Vitest found and passed both the template harness and an authored frontend test; Playwright listed the template E2E and authored E2E specs (**2 tests in 2 files**).
- `python3 scripts/draw_agent_workflow.py` regenerated [`docs/agent-workflow.svg`](../../agent-workflow.svg) with the workspace setup stage between test authoring and backend/frontend implementation.
- `git diff --check` completed without whitespace errors.

Early template checks exposed Playwright module-resolution and Java 25 Mockito self-attach issues. The E2E package/configuration was moved to the template root so authored `e2e/` files resolve the pinned runner, and the baseline health test was changed to standalone MockMvc. The final commands listed above pass with these fixes.

The Playwright discovery command was verified; a browser-driven E2E run was not part of this workspace-setup story. E4 owns execution of the authored acceptance suite after implementation.

## Handoff and limits

E3B-S1 hands E3B-S2 and E3B-S3 a run-specific project skeleton, a shared and reproducible test environment, verified E3A tests, and `.factory/workspace.json`. The next workflow stage is backend generation. Backend and frontend generation and E4 test execution are not implemented by this story; until their handlers are registered, the workflow reports the missing downstream stage rather than claiming the app is complete. This walkthrough is separate from the epic-level `journey.md`, which remains reserved for completion of every E3B story under the [shared journey specification](../README.md#journeymd-specification).
