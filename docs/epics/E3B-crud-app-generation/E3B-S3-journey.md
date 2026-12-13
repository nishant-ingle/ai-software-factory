# E3B-S3 Journey — Generate React screens from the shared contract

## Outcome

E3B-S3 gives each run a tested React CRUD interface whose requests are pinned to the same OpenAPI contract used by E3A and the generated Spring Boot backend. The frontend agent shapes the planned pages and app shell; the factory supplies the reusable data workflows so a model cannot accidentally omit a detail read, update, or delete route.

## End-to-end walkthrough

Take a confirmed Book shelf plan with a `Library` page, `Book` fields `title` and `rating`, and five operations: list books, read one book, create, update, and delete. By the time the run reaches `FRONTEND`, E2B has saved `.factory/plan.json` and `.factory/api-contract.json`, E3A has authored frontend tests with a hash manifest, E3B-S1 has materialized the template, and E3B-S2 has produced a passing backend manifest for those same plan and contract hashes.

[`FrontendStageHandler`](../../../backend/src/main/java/dev/softwarefactory/frontend/FrontendStageHandler.java) checks those handoffs before it asks the model to write anything. It verifies run metadata, revalidates the plan against the shared contract, checks the backend source hashes, and confirms that each E3A frontend test still matches its manifest. A missing backend result or a changed test stops the stage before generation.

The handler then derives the stable network layer. [`FrontendApiClientWriter`](../../../backend/src/main/java/dev/softwarefactory/frontend/FrontendApiClientWriter.java) writes `frontend/src/api.js` with the exact planned method/path allowlist. It encodes path parameters, sends JSON bodies, understands `204 No Content`, and maps backend field errors into `ApiError`. A request for any route outside the contract fails before `fetch` runs.

[`FrontendCrudScaffoldWriter`](../../../backend/src/main/java/dev/softwarefactory/frontend/FrontendCrudScaffoldWriter.java) turns each planned entity, field, page, and operation into `crudConfig.js`, `CrudWorkspace.jsx`, and responsive styles. For the Book shelf, the resulting screen loads the collection, opens the selected book through `GET /api/books/{id}`, posts a new book, saves edits with `PUT /api/books/{id}`, and asks for confirmation before deleting. Loading and empty messages distinguish a slow first request from a collection with no books. A failed request shows a recoverable error; local and backend validation errors appear next to their fields with accessible error associations.

The frontend agent receives the plan, contract, test sources, prior generated files, and the explicit factory-owned boundary. It builds the app shell and planned page presentation around `APP_CONFIG` and `CrudWorkspace`, using semantic page structure and responsive styling. It does not own the API client, CRUD component, tests, Vite config, or package files. The factory validates every returned path and credential guard, requires the app to render its planned pages and workspace, and compares all factory-owned sources with their plan-derived versions before writing.

The template's Vite dev server forwards `/api` requests to the local Spring Boot service at `127.0.0.1:8080`; `VITE_API_BASE_URL` can supply a different API origin. The stage installs the locked frontend dependencies, runs the authored Vitest suite, and creates a Vite production build. It stores `.factory/frontend-manifest.json` with hashes tied to the plan and contract and writes `.factory/frontend-build.log`. The stage result names changed files and reports the build outcome.

## Story-by-story implementation

### E3B-S3 — Generate React screens from the same plan

The workflow already registers this handler as `Stage.FRONTEND` after backend generation. The frontend agent's boundary and expected component composition are documented in [`agents/frontend/AGENTS.md`](../../../agents/frontend/AGENTS.md). [`FrontendAgent`](../../../backend/src/main/java/dev/softwarefactory/frontend/FrontendAgent.java) loads that profile, passes the shared inputs, and requests versioned JSON source output.

The factory owns the repetitive operations and their validation. The CRUD scaffold requires list, detail, create, update, and delete operations for every entity; it rejects a contract gap or unsupported operation instead of inventing a route. The generated `api.js` keeps that same operation set as a runtime allowlist. The model can focus its output on each planned page's shell and presentation while tests exercise actual user actions against the contract-backed component.

The stage verifies E3A test checksums before generation and after source writes. Agent responses are cached by Temporal attempt and repair number, tracked source files are checked against their manifest before reuse, and writes use safe workspace paths and atomic replacement. A failing source check or build is returned as frontend-owned failure context for the configured bounded repair; a terminal build failure retains its manifest and log for inspection.

## Important implementation choices

- **The contract is executable input.** Both the API client and CRUD operation map come from the verified OpenAPI artifact. They are compared with the current plan before any model call.
- **The agent owns presentation; the factory owns CRUD mechanics.** Live generations initially omitted planned routes, so list/detail/create/update/delete behavior is generated deterministically. This keeps the interaction coverage complete without making the model's visual role smaller than necessary.
- **E3A tests are read-only.** If the model echoes a test path in its response, the stage drops that response entry; it never writes model-returned tests. The original workspace tests are checked against their hashes after generation.
- **Frontend and backend share local routing.** The Vite proxy makes the template usable on local machines without deployment infrastructure; a separate API origin is configurable with `VITE_API_BASE_URL`.
- **Build results are part of the artifact.** Source hashes are bound to plan and contract hashes, and npm output is saved in the run workspace rather than being reduced to a transient console message.

## Failure and recovery paths

The stage stops before generation if the plan, OpenAPI file, backend manifest, workspace metadata, or authored frontend test hashes do not match. Unsupported operations and missing CRUD methods fail scaffold creation. Unsafe paths, model edits to factory-owned files, source outside the frontend boundary, or credential-like content are rejected before writes.

When generated source fails validation or the authored tests/build fail, the agent receives the relevant criterion and bounded failure output along with its prior sources. The frontend repair budget defaults to one and is capped at two. If the final build still fails, the stage reports its changed paths, command, status, and bounded log location; it does not mark the frontend complete. Test-file echoes are discarded, and the stage confirms the original E3A test checksums after every write pass.

## Verification trail

- `mvn -B -o test` in `backend/`: **82 tests passed**, with zero failures, errors, or skips. This includes the generated frontend npm integration and all existing workflow, backend, planning, requirement, and test-authoring tests.
- [`FrontendStageHandlerTest`](../../../backend/src/test/java/dev/softwarefactory/frontend/FrontendStageHandlerTest.java): passed contract/backend prerequisites, test preservation and echoed-test handling, retry caching, bounded build repair, manifest creation, and output-conflict checks.
- [`FrontendSourceValidatorTest`](../../../backend/src/test/java/dev/softwarefactory/frontend/FrontendSourceValidatorTest.java) and [`FrontendAgentTest`](../../../backend/src/test/java/dev/softwarefactory/frontend/FrontendAgentTest.java): passed plan coverage, contract-file checks, safe production paths, credential guards, profile loading, and prompt-input checks.
- [`GeneratedFrontendNpmIntegrationTest`](../../../backend/src/test/java/dev/softwarefactory/frontend/GeneratedFrontendNpmIntegrationTest.java): passed the generated CRUD component and authored Vitest tests, then produced the Vite build.
- A temporary, credential-dependent live acceptance test using `gpt-4o-mini` passed the same frontend stage, authored Vitest suite, and Vite production build. Its test source was removed after the successful run; it is not part of the normal test suite.
- The complete suite also passed [`GeneratedBackendMavenIntegrationTest`](../../../backend/src/test/java/dev/softwarefactory/backend/GeneratedBackendMavenIntegrationTest.java), providing the backend-side integration evidence for the preceding E3B story.

## Handoff and limits

E3B-S3 hands the run workspace a plan-driven React app shell, contract-bound client, deterministic CRUD workspace, passing frontend tests/build, and hash-bound source manifest. E3B's three stories now satisfy their acceptance criteria; the epic-level [`journey.md`](./journey.md) walks the whole workspace-to-frontend sequence.

The scaffold supports the standard REST list/detail/create/update/delete shape in the validated plan. Bespoke non-CRUD product behavior remains the app-shell agent's responsibility and must be represented by the plan and tests. The factory builds the app locally; E4 still owns the quality stage and final backend/frontend/E2E acceptance loop, and deployment or containerization is outside this story.
