# E3B-S2 Journey — Generate the planned Spring Boot backend

## Outcome

After E3B-S1 prepares a run-specific project and E3A authors backend tests, the factory now turns the validated E2B plan into a runnable Spring Boot CRUD backend. The backend stage checks the shared API contract and test hashes, asks the backend agent for app-specific Java source, supplies predictable persistence and error-handling files itself, validates the combined source, and runs the generated project's Maven suite. It records source hashes and build status in the run workspace for inspection and safe retries.

This is the separate walkthrough for E3B-S2. The epic-level [`journey.md`](./journey.md) remains deferred until E3B-S3 and the other E3B acceptance criteria are complete.

## End-to-end walkthrough

Picture a run that has just left E3B-S1. Its local workspace already contains the CRUD template, `.factory/workspace.json`, E2B's validated `.factory/plan.json` and `.factory/api-contract.json`, and the backend tests plus checksum manifest authored by E3A. No implementation code has been written yet.

The Temporal backend activity enters [`BackendStageHandler`](../../../backend/src/main/java/dev/softwarefactory/backend/BackendStageHandler.java). Before asking a model to write code, it resolves the workspace safely and checks that the workspace metadata belongs to the current run. It reads the plan, rejects blockers, verifies each authored test against E3A's SHA-256 manifest, then recreates the OpenAPI contract from the plan and compares it with `.factory/api-contract.json`. A contract that has drifted or a test whose bytes have changed stops generation before any agent call.

The stage prepares the pieces whose output should be reproducible. [`BackendMigrationWriter`](../../../backend/src/main/java/dev/softwarefactory/backend/BackendMigrationWriter.java) maps the plan's closed set of field types to SQL and produces a versioned Flyway migration. [`BackendRepositoryWriter`](../../../backend/src/main/java/dev/softwarefactory/backend/BackendRepositoryWriter.java) creates concrete `JdbcTemplate` repositories with parameterized SQL, while [`BackendExceptionHandlerWriter`](../../../backend/src/main/java/dev/softwarefactory/backend/BackendExceptionHandlerWriter.java) supplies the common validation and not-found response shape. These files are derived from the plan and factory contract, so they do not depend on a model choosing its own table layout or error convention.

Next, [`BackendAgent`](../../../backend/src/main/java/dev/softwarefactory/backend/BackendAgent.java) loads the backend role instructions and receives the plan, the unchanged OpenAPI contract, the verified E3A backend tests, Java/SQL naming conventions, and any prior generated source or repair context. It returns a versioned JSON list of files. For every planned entity, the model owns the entity record, request DTO, service, and controller; the factory owns the repository, API exception handler, and SQL migration.

Before writing, [`BackendSourceValidator`](../../../backend/src/main/java/dev/softwarefactory/backend/BackendSourceValidator.java) checks the model's response shape, path boundary, duplicate paths, source size, and credential-like values. It then validates the assembled backend as a whole: every required entity class exists, every planned route and HTTP method matches exactly, no extra route is present, each input preserves its planned JSON name and has its own validation constraint, mutation controllers use `@Valid`, and the migration contains the planned tables and columns. Writes use temporary files and atomic moves. The stage also rechecks every E3A artifact hash after generation to detect any test-file change.

The stage runs `mvn -B -f backend/pom.xml test` through [`MavenBackendBuildRunner`](../../../backend/src/main/java/dev/softwarefactory/backend/MavenBackendBuildRunner.java). The generated test suite boots the app, allowing Flyway to apply the schema, and exercises create, list, get, update, invalid-input rejection, delete, and missing-record behavior over HTTP. If source validation or Maven fails, the agent receives the failure details and prior generated files for the configured bounded repair attempt. A passing run records `.factory/backend-manifest.json` with source hashes, plan and contract hashes, and the last build result; Maven output is retained in `.factory/backend-build.log`.

## Story-by-story implementation

### E3B-S2 — Generate backend and shared API contract

The stage is registered as `Stage.BACKEND` and implemented by `BackendStageHandler`. Its inputs connect three earlier outputs: E2B's plan, E2B's shared OpenAPI contract, and E3A's test sources and manifest. E2B now writes the contract from the validated plan; E3A reads and checks that same artifact before authoring tests. This closes the handoff so E3A, backend-dev, and the later frontend agent can share one API definition.

The backend agent's scope is expressed in [`agents/backend/AGENTS.md`](../../../agents/backend/AGENTS.md) and enforced in code. The backend source validator rejects source outside the generated Java package, unsafe paths, secrets matching its credential guards, route drift, and input fields that lack validation. Generated persistence uses the template's Spring JDBC and H2 setup; Flyway applies the deterministic migration at application startup. The template's dependencies and authored tests remain outside the model's write boundary.

Generation responses are cached by Temporal activity attempt and repair number, so a retried activity can reuse the same model response instead of silently consuming another model call and getting different files. The backend manifest binds the saved source to the exact plan and contract hashes. If a tracked source file is edited afterward, the handler refuses to continue as though the prior output were still trusted.

## Important implementation choices

- **One API contract across the handoffs.** E2B writes `.factory/api-contract.json`; E3A and E3B-S2 both verify it against the plan, and the agent receives that exact contract. E3B-S3 is intended to consume the same artifact.
- **AI writes app-specific classes; the factory writes the stable plumbing.** Early live generations varied in their repository interfaces, migrations, and exception advice. Making those three pieces deterministic gives the model a narrower job and lets the same CRUD contract compile and run consistently.
- **Persistence remains local and small.** Generated apps use the template's Spring Boot, `JdbcTemplate`, H2, and Flyway stack. Database identifiers come from validated plan names and values go through prepared parameters.
- **The tests stay read-only.** E3B-S2 verifies E3A hashes before generation and after source writes. The agent receives test contents as context but cannot write test paths.
- **Repair is bounded.** `factory.backend.max-build-repairs` defaults to one and is capped at two. The stage records a failed build and its bounded log even when repair does not recover the backend.
- **The stage result reports evidence.** It names changed files and links the Maven log and hash manifest inside the run workspace rather than treating generated source as proof of a passing build.

## Failure and recovery paths

Missing workspace metadata, an invalid plan, a blocked plan, a changed E3A test, or a contract that differs from the plan fails before model generation. Symlinks and paths that escape the run workspace are rejected. The writer refuses to overwrite an untracked conflicting file, and a saved backend manifest whose inputs or source hashes no longer match is treated as unsafe to repair.

Malformed model JSON, files outside the backend boundary, credential-like output, missing classes or routes, validation gaps, and migration mismatches are rejected before the stage reports success. When a repair is allowed, the model receives the failed criterion, bounded Maven output when available, and its prior source. After the repair budget is exhausted, the stage reports a failed backend result and keeps the last generated files, manifest, and build log available for diagnosis.

During implementation, the initially configured OpenAI model name returned a provider 404. The live acceptance run was repeated against the available `gpt-4o-mini` model and passed. Generated-project checks also exposed environment-specific issues: Mockito's inline mock maker attempted JVM self-attachment, and the restricted test process could not bind a local HTTP port. The template integration test now uses a plain JUnit test with a real ephemeral-port Spring Boot server, and the generated app integration check was run with the local port permission it requires.

## Verification trail

- `mvn -B -o test` in `backend/`: **68 tests passed**, with zero failures, errors, or skips. This includes backend stage, source-boundary, API contract, migration, repository, and workflow tests.
- [`GeneratedBackendMavenIntegrationTest`](../../../backend/src/test/java/dev/softwarefactory/backend/GeneratedBackendMavenIntegrationTest.java): passed against a copied template with generated Book CRUD source; Flyway started and the HTTP integration suite passed.
- [`BackendStageHandlerTest`](../../../backend/src/test/java/dev/softwarefactory/backend/BackendStageHandlerTest.java): passed checks for required artifacts, source hashing and reuse, bounded repair, test tampering, and conflicting output.
- [`BackendSourceValidatorTest`](../../../backend/src/test/java/dev/softwarefactory/backend/BackendSourceValidatorTest.java): passed checks for exact planned routes, unsafe source and secrets, migration boundaries, unsupported types, and per-field validation constraints.
- A temporary, credential-dependent live acceptance test called `gpt-4o-mini`, generated a Book backend in a disposable workspace, and passed the generated Maven suite. That temporary test source and its generated workspace were removed after the successful run; no credential or generated run output is committed.
- `python3 scripts/draw_agent_workflow.py` regenerated [`docs/agent-workflow.svg`](../../agent-workflow.svg) to show the backend stage consuming the shared API contract.
- `git diff --check` completed after the source and journey edits with no whitespace errors.

## Handoff and limits

E3B-S2 hands the run-specific project a plan-matched Spring Boot backend, deterministic schema and persistence files, a passing Maven result when successful, and hash-bound artifacts for retries and inspection. The work is entirely local to each run workspace and does not add container orchestration.

E3B-S3 still needs to generate the React screens against the shared API contract. E4 still needs to run the full backend, frontend, and end-to-end acceptance suite and own the final acceptance decision and cross-stack repair loop. This story's Maven run proves the backend integration path; it does not claim that the full generated application or E3B epic is complete.
