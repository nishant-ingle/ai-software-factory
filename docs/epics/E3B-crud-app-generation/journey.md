# E3B Journey — From isolated workspace to runnable CRUD app

## Outcome

E3B takes a validated implementation plan and E3A-authored tests and leaves a run-specific local project with a generated Spring Boot backend and React CRUD interface. Workspace setup, backend generation, and frontend generation share the same run directory, plan hash, API contract, and test manifests, so each handoff can be checked before the next stage builds on it.

## End-to-end walkthrough

Imagine a confirmed Book shelf application with a `Library` page and a `Book` entity containing `title` and `rating`. E2B has already saved the plan and OpenAPI contract; E3A has written tests against that plan before any app implementation begins. When the workflow reaches E3B, it uses the run ID to work inside that run's local workspace. Another run gets a different directory and cannot reuse these source files by accident.

### 1. Prepare the project before implementation

E3B-S1 reads the versioned [`templates/crud-app`](../../../templates/crud-app/README.md) baseline and verifies its supported project type and file hashes. It validates E3A's test manifest and checks each test's SHA-256 before copying anything. Template files are copied only where they do not conflict, the authored tests stay byte-for-byte unchanged, and `.factory/workspace.json` records the run and template identity. An unsafe path, a changed test, or a conflicting file stops setup without deleting the workspace.

The workspace now contains the Spring Boot and Maven setup, React/Vite and Vitest setup, and Playwright configuration. This gives later stages the same local build environment in every run while keeping each project's files inspectable on disk.

### 2. Build the backend against the shared API

E3B-S2 verifies the plan and `.factory/api-contract.json` against one another and checks the authored backend test hashes. It writes deterministic infrastructure from the plan: concrete JDBC repositories, common API error handling, and a Flyway migration. The backend agent writes the entity, request DTO, service, and controller source within its assigned Java boundary.

Before writing, source validation checks that generated routes exactly match the contract, every planned input field is represented and validated, the migration covers the schema, and no secret-like content or out-of-bound path is present. The stage runs the generated Maven suite, including its Spring Boot HTTP integration checks, then records backend source hashes, input hashes, build status, and a bounded log in `.factory/backend-manifest.json` and `.factory/backend-build.log`.

### 3. Generate the frontend and check it against that backend

E3B-S3 enters only after the backend manifest reports a passing build and matches the current plan and contract hashes. It also checks the E3A frontend test manifest again. The factory writes the browser client and reusable CRUD workspace directly from the shared contract and plan. For the Book shelf, the resulting controls list books, open the selected record with GET-by-ID, create with POST, update with PUT, and request confirmation before DELETE. The component presents loading, empty, request-error, and field-validation states and adapts to narrow screens.

The frontend agent supplies the named pages and application presentation around those factory-owned files. The app shell renders planned page names and descriptions and composes the CRUD workspace. It cannot change the API client, endpoint table, authored tests, package files, or Vite setup. This gives the model room to express the app's visual organization while keeping the mechanics tied to the plan.

The generated Vite app uses a local `/api` proxy to reach Spring Boot at `127.0.0.1:8080`; `VITE_API_BASE_URL` configures a different API origin. The frontend stage runs `npm ci`, the authored Vitest suite, and the Vite production build. It records frontend source hashes plus plan/contract hashes in `.factory/frontend-manifest.json` and keeps the command output in `.factory/frontend-build.log`. When the generated project is later started locally, those files and the Vite proxy let a developer exercise the screens against the generated API.

### 4. Hand off to quality checks

When PLAN, TEST_AUTHORING, WORKSPACE_SETUP, BACKEND, and FRONTEND complete, the Temporal workflow proceeds to QUALITY. E4 owns the final backend/frontend/E2E check and routes a reported backend or frontend failure to its owning stage within the configured repair loop. E3B-S3's passing frontend suite and build are evidence for the implementation stage; they do not replace E4's end-to-end acceptance decision.

## Story-by-story implementation

### E3B-S1 — Prepare isolated project workspace from template

[`WorkspaceSetupStageHandler`](../../../backend/src/main/java/dev/softwarefactory/runs/WorkspaceSetupStageHandler.java) overlays the versioned CRUD template into a run-specific workspace, verifies E3A artifacts, rejects unsafe paths, secrets, and conflicts, and saves template/test metadata. The stage runs after TEST_AUTHORING and before BACKEND. The detailed implementation walkthrough is [E3B-S1 journey](./E3B-S1-journey.md).

### E3B-S2 — Generate backend and shared API contract

[`BackendStageHandler`](../../../backend/src/main/java/dev/softwarefactory/backend/BackendStageHandler.java) checks the plan, contract, test hashes, and workspace identity; generates stable persistence/error/migration files; invokes the backend agent for app-specific Java; validates the assembled backend; and runs Maven with bounded repair. Its manifest binds generated files to the plan and contract. See the [E3B-S2 journey](./E3B-S2-journey.md).

### E3B-S3 — Generate React screens from the same plan

[`FrontendStageHandler`](../../../backend/src/main/java/dev/softwarefactory/frontend/FrontendStageHandler.java) requires a passing, hash-valid E3B-S2 backend and unchanged frontend tests. [`FrontendApiClientWriter`](../../../backend/src/main/java/dev/softwarefactory/frontend/FrontendApiClientWriter.java) creates the contract allowlist and request helper; [`FrontendCrudScaffoldWriter`](../../../backend/src/main/java/dev/softwarefactory/frontend/FrontendCrudScaffoldWriter.java) derives entity forms and CRUD actions from the plan; [`FrontendAgent`](../../../backend/src/main/java/dev/softwarefactory/frontend/FrontendAgent.java) generates the page shell and presentation. Source validation protects the file boundary and factory outputs. The stage saves plan/contract-bound frontend hashes and a passing npm test/build result. Its separate implementation narrative is the [E3B-S3 journey](./E3B-S3-journey.md).

## Important implementation choices

- **A run owns one persistent local workspace.** Run IDs select isolated directories; each story validates relevant metadata and checksums before relying on prior output. Workspaces are retained for inspection.
- **Tests precede application code.** E3A produces the tests and manifest consumed by E3B-S1, S2, and S3. E3B preserves the files and verifies their hashes rather than asking implementation agents to edit them.
- **One contract crosses every implementation handoff.** E2B writes the OpenAPI contract. E3A tests it, E3B-S2 checks and uses it, and E3B-S3 derives both the browser client and CRUD operation map from the same artifact.
- **Stable plumbing is factory-owned.** The factory supplies deterministic persistence and schema files on the backend, then the contract client and CRUD interaction layer on the frontend. Agents focus on app-specific source and presentation.
- **Retries are bounded and auditable.** Agent responses are cached by attempt and repair number, tracked source hashes prevent silent drift, and build logs/manifests remain with each workspace. E4 separately owns its quality feedback loop.
- **The MVP stays local.** The output is a normal Spring Boot/Vite project in a local directory. E3B adds neither containers nor deployment orchestration.

## Failure and recovery paths

Workspace setup refuses malformed manifests, changed tests, symlinks, traversal paths, secret-bearing template files, and conflicting destinations. It leaves the run directory available for inspection rather than deleting it.

Backend generation stops before a model call when the plan, OpenAPI contract, workspace, or test hashes do not agree. Generated code must satisfy route and field validation and pass Maven; a failed check can use the configured bounded repair, with the last source, manifest, and log retained.

Frontend generation checks the same inputs and a passing backend manifest before invoking the frontend agent. It rejects unsupported CRUD shapes, route drift, secrets, unsafe source paths, and edits to factory-owned files. Test-path echoes are ignored as model output, and the original tests are rechecked after writes. If Vitest or Vite fails, the frontend agent receives the failure and prior output for its bounded repair; an exhausted repair budget reports failure with changed paths and the build log.

## Verification trail

- `mvn -B -o test` in `backend/`: **82 tests passed**, with zero failures, errors, or skips. This includes workflow ordering/replay, workspace setup, backend and frontend stage checks, and generated-app integration tests.
- [`GeneratedBackendMavenIntegrationTest`](../../../backend/src/test/java/dev/softwarefactory/backend/GeneratedBackendMavenIntegrationTest.java) passed the generated Spring Boot project and its HTTP CRUD suite.
- [`GeneratedFrontendNpmIntegrationTest`](../../../backend/src/test/java/dev/softwarefactory/frontend/GeneratedFrontendNpmIntegrationTest.java) passed the generated React CRUD component and authored Vitest suite, followed by a Vite production build.
- [`GenerationWorkflowTest`](../../../backend/src/test/java/dev/softwarefactory/runs/GenerationWorkflowTest.java) passed workflow sequencing, activity retry, Temporal replay, and bounded quality-repair cases.
- A temporary, authorized `gpt-4o-mini` live frontend acceptance run passed generation, Vitest, and Vite build. The credential-dependent test source and disposable output were removed after verification.
- The separate walkthroughs record the verification performed when E3B-S1 and E3B-S2 were completed: [E3B-S1](./E3B-S1-journey.md#verification-trail) and [E3B-S2](./E3B-S2-journey.md#verification-trail).

## Handoff and limits

E3B now hands E4 a run workspace containing a plan-matched Spring Boot backend, plan-matched React screens, preserved E3A tests, build logs, and hash-bound manifests. E4 still owns the quality stage and final cross-stack acceptance loop. E3B currently generates the standard CRUD operation shape in the plan; bespoke business workflows must be represented by the plan and authored tests. The generated app is built and kept locally but is not automatically deployed or containerized.
