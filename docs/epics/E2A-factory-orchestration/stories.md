# E2A — Factory run orchestration

## Epic outcome

Each confirmed requirements snapshot is processed by a visible, durable Temporal workflow.

## Epic completion acceptance criterion

After all E2A stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented, how run creation, workflow execution, status, and concurrency fit together, and point to the relevant workflow/activity behavior and verification evidence. Describe implemented behavior accurately; do not create this file before E2A is complete.

### E2A-S1 — Create a generation run from a confirmed snapshot

**Story:** As the factory, I can start exactly one run from an explicitly confirmed requirements version.

**Prerequisites:** E1-S4. **Features:** Run record, snapshot reference, Temporal workflow start, idempotency key. **Steps:** Define run status model → implement run creation service → start workflow with run/snapshot IDs → persist workflow ID → expose run read API.

**Acceptance criteria:** Drafts are rejected; run references immutable snapshot; one confirmation creates at most one run; workflow receives identifiers rather than oversized payloads; run is queryable after restart.

**Unit/integration tests:** Reject draft; idempotent creation; workflow start failure handling; persistence and retrieval; workflow test with mocked activities.

**UI/UX:** Not applicable beyond returning a stable run ID and status for E5 UI.

### E2A-S2 — Execute sequential agent stages with retries

**Story:** As the factory, I can run E2B planning, E3A test authoring, E3B implementation, and E4 validation in order and recover from transient activity failures.

**Prerequisites:** E2A-S1 and the E2B, E3A, E3B, and E4 stage-handler contracts. **Features:** Sequential workflow stages; activity timeouts/retries; bounded attempts; terminal failure state. **Steps:** Define workflow interface → implement workflow and activity boundaries → configure retry/timeout policies → persist stage outcomes.

**Acceptance criteria:** Stages run E2B planner/API contract → E3A test authoring → E3B workspace setup → E3B backend-dev → E3B frontend-dev → E4 checks; tests are authored before implementation and executed after implementation; activity side effects and model calls occur in activities; transient activity retries are bounded; failed quality checks route to the owning E3B agent and return to quality checks; the repair loop has a separate maximum-attempt limit and exits as passed or failed; workflow resumes according to Temporal history after worker restart.

**Unit/integration tests:** Workflow ordering proves E2B → E3A → E3B → E4; retry then success; retry exhaustion; check → repair → recheck loop; loop limit exits failed; terminal failure state; deterministic history replay.

**UI/UX:** The confirmation screen shows the stable run ID and current status; E5 supplies the detailed progress dashboard from this API.

### E2A-S3 — Read run and stage status

**Story:** As a user, I can see the current stage and outcome of my generation run.

**Prerequisites:** E2A-S2. **Features:** Run status query, stage list, timestamps, concise error/result fields. **Steps:** Define status DTO → query Temporal and/or persisted projection → expose API → ensure frontend can poll or subscribe.

**Acceptance criteria:** Status distinguishes queued/running/completed/failed; each stage has pending/running/completed/failed; errors are actionable and do not expose secrets; status refresh reflects workflow transitions.

**Unit/integration tests:** DTO mapping for each status; unknown run handling; status refresh after activity completion. This MVP is single-user until a later authentication epic adds ownership; run IDs are unguessable UUIDs.

**UI/UX:** Provide a stable API for E5's progress dashboard; the UI must not need to understand Temporal internals.

### E2A-S4 — Limit concurrent generation activity execution

**Story:** As the factory operator, I can allow multiple projects to make progress while keeping local resource use bounded.

**Prerequisites:** E2A-S2. **Features:** Configurable worker capacity with a default of two concurrent generation activities across all runs; extra confirmed runs remain queued. Each run's stages remain sequential. **Steps:** Add a configuration property with default `2` → apply it to the Temporal worker's generation activity execution capacity → expose queued/running status through the run model → document local override.

**Acceptance criteria:** At most two generation activities execute simultaneously by default; the setting can be overridden without code changes; submissions are accepted while capacity is full and wait in the task queue; no run executes two sequential stages concurrently; one run's activity cannot access another run's workspace; queueing does not cause a workflow failure.

**Unit/integration tests:** Configuration default and override; worker does not exceed configured active activity count under multiple runs; additional runs remain pending until capacity frees; per-run stage ordering remains intact; independent workspaces under concurrent execution.

**UI/UX:** Run status distinguishes queued/waiting from actively running. No operator control panel is required for the MVP.
