# E2A journey — From confirmed requirements to a durable run

E2A turns E1's immutable, confirmed requirements snapshot into a durable Temporal workflow with visible run and stage state. A run can wait for worker capacity, recover its launch after a Temporal outage, retry transient activity failures, and repeat quality checks through a bounded developer repair loop.

## End-to-end walkthrough

The user finishes the requirements conversation, reviews the consolidated draft, and explicitly confirms version 1. `RequirementsController.confirm` validates that exact version, stores the immutable snapshot and unique confirmed-submission row in one transaction, then publishes a confirmation event. The `ConfirmedRequirementsListener` handles that event only after commit, so E2A never launches from an uncommitted or partially saved snapshot.

`RunService.submit` verifies the session, submission, and snapshot all refer to the confirmed version. `RunWriteService` creates one UUID-backed run, assigns a stable Temporal workflow ID, and seeds five visible stage rows as pending. The database's unique `(session_id, version)` constraint makes the confirmed snapshot the idempotency key. The browser also posts to `POST /api/runs` after confirmation; this second request returns the same run and the confirmation screen displays its ID and current status.

The Temporal client starts `GenerationWorkflow` with only the run ID, session ID, version, activity retry limit, and repair limit. The workflow runs on the `software-factory` task queue. One Spring Boot process hosts the worker, with a default of two concurrent activity slots across runs. If both slots are busy, additional activity tasks wait in Temporal while their persisted run state remains queued until `startRun` gets a slot. Stages inside each run stay sequential.

The workflow records stage transitions through Temporal activities and the H2 projection. It dispatches E2B planning, E3A test authoring, E3B workspace setup, E3B backend implementation, E3B frontend implementation, and E4 quality checks in that order. A failed quality check names its owner: the workflow sends the check result and failed criterion to the owning E3B developer stage, then runs E4 quality checks again. Activity retries and this larger repair loop have separate limits. Every stage invocation receives the path for its own run workspace, derived as `<FACTORY_WORKSPACE_ROOT>/<run-id>`; the default root is `./output-projects`.

The user can read `GET /api/runs/{runId}` at any time. It returns the run state and ordered stage attempts, including timestamps and concise, redacted failure summaries. If Temporal is unavailable during launch, E2A keeps the row queued with a safe message. Startup recovery scans confirmed submissions without a run and queued runs, then retries launch with the same workflow ID. Repeated confirmation and repeated API submission therefore converge on the same persisted run.

## Story-by-story implementation

### E2A-S1 — Create a generation run from a confirmed snapshot

`ConfirmedRequirementsEvent` and `ConfirmedRequirementsListener` connect E1's transactional confirmation to run creation. `RunService` rejects unconfirmed or missing snapshots, derives idempotency from the confirmed session/version, and delegates durable writes to `RunWriteService`. `GenerationWorkflowStarter` isolates workflow launch behind a small boundary; `TemporalConfiguration` starts the workflow with identifiers rather than serializing the full requirements payload. `RunsController` exposes submission and lookup routes. A database reopen test proves the run and its pending stage rows remain queryable after process state is gone.

Key files: [RequirementsController.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementsController.java), [ConfirmedRequirementsListener.java](../../../backend/src/main/java/dev/softwarefactory/runs/ConfirmedRequirementsListener.java), [RunService.java](../../../backend/src/main/java/dev/softwarefactory/runs/RunService.java), [RunWriteService.java](../../../backend/src/main/java/dev/softwarefactory/runs/RunWriteService.java), [RunsController.java](../../../backend/src/main/java/dev/softwarefactory/runs/RunsController.java), and [schema.sql](../../../backend/src/main/resources/schema.sql).

### E2A-S2 — Execute sequential agent stages with retries

`GenerationWorkflowImpl` owns deterministic orchestration only. The ordered stages are `PLAN`, `TEST_AUTHORING`, `WORKSPACE_SETUP`, `BACKEND`, `FRONTEND`, and `QUALITY`; activity calls, persistence, stage-handler dispatch, and filesystem preparation stay outside workflow code. The workspace setup stage was added with Temporal versioning so existing workflow histories replay without the new stage while new histories include it. Each activity gets a 30-minute start-to-close timeout and a configured maximum number of attempts. Quality repair attempts are counted separately, route only to a named backend or frontend owner, and end in a clear terminal failure when ownership is missing or the repair limit is reached.

`GenerationActivitiesImpl` persists stage start and finish state and dispatches through `GenerationStageHandler`. `RunWorkspaceService` creates a distinct direct child directory for the current run and rejects a run-directory symlink that escapes the configured root. The test suite checks stage order, activity retry, retry exhaustion, owner-directed repair, repair-limit exhaustion, and deterministic replay of a completed Temporal history.

Key files: [GenerationWorkflowImpl.java](../../../backend/src/main/java/dev/softwarefactory/runs/GenerationWorkflowImpl.java), [GenerationActivities.java](../../../backend/src/main/java/dev/softwarefactory/runs/GenerationActivities.java), [GenerationActivitiesImpl.java](../../../backend/src/main/java/dev/softwarefactory/runs/GenerationActivitiesImpl.java), [GenerationStageHandler.java](../../../backend/src/main/java/dev/softwarefactory/runs/GenerationStageHandler.java), and [RunWorkspaceService.java](../../../backend/src/main/java/dev/softwarefactory/runs/RunWorkspaceService.java).

### E2A-S3 — Read run and stage status

`GET /api/runs/{id}` reads the persisted run projection and stage attempt history. It distinguishes queued, running, completed, and failed runs, and pending, running, completed, and failed stages. Error summaries are sanitized and capped before persistence. The current confirmation screen displays the run ID and current status; E5 can build its detailed progress view on this stable API without depending on Temporal internals.

Key files: [RunContracts.java](../../../backend/src/main/java/dev/softwarefactory/runs/RunContracts.java), [RunService.java](../../../backend/src/main/java/dev/softwarefactory/runs/RunService.java), [RunsController.java](../../../backend/src/main/java/dev/softwarefactory/runs/RunsController.java), and [App.jsx](../../../frontend/src/App.jsx).

### E2A-S4 — Limit concurrent generation activity execution

`TemporalConfiguration` applies `factory.temporal.max-concurrent-activities`, defaulting to `2`, through Temporal `WorkerOptions`. The value can be changed with `FACTORY_MAX_CONCURRENT_ACTIVITIES`; invalid values below one fail fast. Temporal queues additional work when both activity slots are occupied, while each workflow's own stage loop remains sequential. Each stage handler receives only the path resolved for that run ID, and the workspace resolver prevents accidental aliasing through symlinks.

Key files: [TemporalConfiguration.java](../../../backend/src/main/java/dev/softwarefactory/runs/TemporalConfiguration.java), [application.yml](../../../backend/src/main/resources/application.yml), [.env.example](../../../.env.example), and [README.md](../../../README.md).

## Important implementation choices

- The run is a projection for API/UI reads; Temporal history is the workflow's durable execution record. The workflow input carries stable IDs and small control settings, not the full requirements document.
- The after-commit event is the automatic handoff. The browser's explicit `POST /api/runs` is an idempotent read-after-submit path, so the UI gets the run object even if the event listener created it first.
- A single worker handles both workflow and activity task polling. Workflow threads waiting on activities do not use activity slots; the configured limit applies to active activities across all runs.
- Workspace naming is deterministic from the UUID and the configured root. E3B-S2 will materialize the CRUD template in this run-scoped directory; E2A only establishes and passes the boundary.
- Workflow history is replay-tested to catch nondeterministic workflow changes. No custom replay or sticky-execution configuration is needed in this MVP.

## Failure and recovery paths

- A draft, stale version, or unconfirmed snapshot cannot create a run. Repeated confirmation or submission for the same confirmed version returns one run because both the service and database enforce that identity.
- A Temporal launch exception leaves the run queued with a generic safe summary. `RunRecoveryListener` retries queued launches after startup; an already-started workflow ID is treated idempotently.
- A transient stage activity is retried up to the configured activity attempt limit. Exhaustion marks the current stage and run failed. A quality failure with a valid owner gets a bounded repair and recheck; missing ownership or exhausted repairs is terminal.
- A configured stage directory that is a symlink outside the workspace root is rejected. Stage-handler errors are redacted before they are exposed through run status.
- E3A test authoring and E2B planning are registered. E3B and E4 have not registered their production handlers yet. With no handler for a later stage, E2A fails explicitly with `StageNotConfigured`; it never marks an unimplemented generation stage as successful.

## Verification trail

- `cd backend && mvn -o test -q` — **21 tests passed**, with no failures or errors. Coverage includes API confirmation and idempotency, run persistence across a database reopen, queued launch retry, Temporal workflow ordering and replay, bounded activity retries, explicit non-retryable missing-handler failure, quality repair routing and limit, three-run activity-capacity behavior, per-run workspace separation and symlink rejection, and error redaction. See [GenerationWorkflowTest.java](../../../backend/src/test/java/dev/softwarefactory/runs/GenerationWorkflowTest.java), [GenerationActivitiesImplTest.java](../../../backend/src/test/java/dev/softwarefactory/runs/GenerationActivitiesImplTest.java), [RunServiceTest.java](../../../backend/src/test/java/dev/softwarefactory/runs/RunServiceTest.java), [RunWorkspaceServiceTest.java](../../../backend/src/test/java/dev/softwarefactory/runs/RunWorkspaceServiceTest.java), [TemporalCapacityTest.java](../../../backend/src/test/java/dev/softwarefactory/runs/TemporalCapacityTest.java), [RequirementsApiTest.java](../../../backend/src/test/java/dev/softwarefactory/requirements/RequirementsApiTest.java), and [RequirementSessionPersistenceTest.java](../../../backend/src/test/java/dev/softwarefactory/requirements/RequirementSessionPersistenceTest.java).
- `git diff --check` — passed.
- `npm install --no-audit --no-fund` installed the pinned frontend packages and generated [package-lock.json](../../../frontend/package-lock.json); `npm run build` then passed with Vite 7.3.0. The README now uses `npm ci` so future installs reproduce this dependency tree.

## Handoff and limits

E2A dispatches to the E2B planning and E3A test-authoring handlers, and E3B-S1 has since registered `WORKSPACE_SETUP` against `GenerationStageHandler`. The workflow stages, Temporal task queue, retry policy, persisted status, run-scoped workspace path, and capacity limit are in place. The run contract is single-user and local, backed by H2 and one Spring Boot worker. The confirmation view only shows a run ID/status notice; a detailed run dashboard and artifact download remain E5 work. Backend/frontend code generation and quality checks remain the responsibility of their owning epics.
