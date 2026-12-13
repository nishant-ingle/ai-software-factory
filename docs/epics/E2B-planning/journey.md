# E2B journey — From confirmed snapshot to validated plan

E2B takes the immutable requirements snapshot created by E1, turns it into a structured implementation plan and API outline, checks every important element against the confirmed text, and saves the result inside the run's workspace. The downstream test-authoring and implementation stages receive a stable file they can share without making another requirements interview or relying on mutable session state.

## End-to-end walkthrough

Imagine someone has confirmed a small book-tracking app. E1 has stored the final draft in `requirement_snapshot` and a matching row in `confirmed_submission`; E2A has created a run for that same session and version. When the workflow reaches `PLAN`, `GenerationActivitiesImpl` selects the `PlanningStageHandler` registered for that stage and passes it the run ID and run-specific workspace path.

The handler queries the confirmed submission and immutable snapshot together. It does not read the editable requirement session. If the run cannot be tied to a confirmed snapshot, planning stops with a clear `ConfirmedSnapshotMissing` or `ConfirmedSnapshotInvalid` failure before asking a model to make a plan.

`PlannerAgent` loads the repository's shared `AGENTS.md` and the planner-specific [`agents/planner/AGENTS.md`](../../../agents/planner/AGENTS.md). It builds a source catalogue with stable IDs for the app name and purpose, users, entities and fields, features, screens, authentication, constraints, and confirmed assumptions. It sends those instructions, the immutable draft, and the catalogue to the configured planner model. Ollama is the default; `FACTORY_PLANNER_PROVIDER` and `FACTORY_PLANNER_MODEL` can select the provider and model independently of the requirement-gatherer defaults. The provider adapter supports Ollama JSON chat and OpenAI-compatible JSON chat completions.

The model returns one JSON plan with schema version `1.0`. In the book example, the plan preserves the app name and purpose, includes the confirmed `Book` entity and its exact `title` and `readAt` field types, maps the requested reading-list features and `Library` screen to pages and API operations, and ties those elements to acceptance criteria using the source IDs. Confirmed assumptions must be repeated exactly. Unsupported needs carry a reason and source references; blocking needs are also listed in `blockers`.

`PlanValidator` checks the schema, source catalogue, entity and field set, exact confirmed app name/purpose/field names/types, source references, criteria links, safe HTTP paths, assumptions, and unsupported requirements. For each entity, it also requires one collection GET/POST pair and matching item GET/PUT/DELETE routes; incomplete plans fail in E2B instead of passing validation and failing later in the frontend or integration stage. Every confirmed entity must appear in acceptance criteria, API operations, and pages unless it is explicitly reported unsupported. Every feature and requested screen must also have plan coverage or an unsupported report. The output is then written to `<run-workspace>/.factory/plan.json` using a temporary file followed by an atomic move where the filesystem supports it. The registered E3A and E3B stage handlers consume that plan and its shared API contract.

## Story-by-story implementation

### E2B-S1 — Create a bounded implementation plan

The planning capability is split at clear boundaries. [`PlanningModel`](../../../backend/src/main/java/dev/softwarefactory/planning/PlanningModel.java) isolates model calls; [`HttpPlanningModel`](../../../backend/src/main/java/dev/softwarefactory/planning/HttpPlanningModel.java) handles Ollama and OpenAI-compatible request formats and classifies provider errors; [`PlannerProfileLoader`](../../../backend/src/main/java/dev/softwarefactory/planning/PlannerProfileLoader.java) loads both instruction files; [`PlannerAgent`](../../../backend/src/main/java/dev/softwarefactory/planning/PlannerAgent.java) assembles prompts and checks the JSON shape; and [`PlanValidator`](../../../backend/src/main/java/dev/softwarefactory/planning/PlanValidator.java) applies deterministic traceability and boundedness rules.

[`PlanningStageHandler`](../../../backend/src/main/java/dev/softwarefactory/planning/PlanningStageHandler.java) implements E2A's `PLAN` stage. It reads only the confirmed snapshot, invokes the planner, and saves the versioned artifact in the run workspace. A valid plan completes the stage. A valid plan that reports blocking needs is still saved for inspection, then returns a failed stage result so E2A does not send a blocked plan to later stages. Invalid planner output fails with a useful reason and does not create a misleading plan artifact.

The epic uses “validated plan” deliberately: this slice validates a plan in code; it does not add a separate user plan-review or approval screen. E1's explicit confirmation remains the authorization to start the run.

## Important implementation choices

- The run is joined to `confirmed_submission` and `requirement_snapshot` when loading input. Mutable drafts cannot drift underneath a running workflow.
- Source IDs make the plan auditable. Downstream stages can identify which confirmed feature, screen, entity, field, or constraint led to each plan element.
- The validator preserves the app purpose and exact field names and types, rejects unconfirmed entities and fields, and checks that confirmed requirements are represented or explicitly reported as unsupported.
- The plan artifact belongs to the individual run directory. The `.factory/plan.json` path gives later handlers a shared contract without adding plan-specific database state or a separate service.
- Provider selection is configurable: Ollama remains the local default, and OpenAI-compatible chat completions can be selected with `FACTORY_PLANNER_PROVIDER=openai`. Model requests are made inside the E2A activity boundary, where Temporal applies its configured retry policy.

## Failure and recovery paths

- A missing or unreadable confirmed snapshot fails before model invocation.
- Invalid JSON, missing fields, unknown properties, invented or altered confirmed fields, missing source links, invalid API paths/methods, or unreported known unsupported needs fail validation with a reason. These deterministic failures are non-retryable because repeating the same malformed output is not useful.
- Provider connection failures and HTTP 5xx/429 responses are retryable. E2A applies the configured activity retry limit; once exhausted, its persisted stage and run state show failure.
- A plan that correctly identifies a blocking unsupported need remains available at `.factory/plan.json`, while the failed `PLAN` result prevents test authoring or implementation from proceeding.
- Artifact writes use a temporary sibling file and atomic replacement where supported. If writing fails, the activity reports `PlanArtifactWriteFailure` instead of marking the stage complete.

## Verification trail

- `cd backend && mvn -o test -q` — **36 backend tests passed**, with zero failures, errors, or skips. This includes the E2A workflow, retry, capacity, and persistence tests and all E2B tests.
- E2B-specific coverage: **15 tests** across [`PlannerAgentTest`](../../../backend/src/test/java/dev/softwarefactory/planning/PlannerAgentTest.java), [`PlanValidatorTest`](../../../backend/src/test/java/dev/softwarefactory/planning/PlanValidatorTest.java), [`HttpPlanningModelTest`](../../../backend/src/test/java/dev/softwarefactory/planning/HttpPlanningModelTest.java), and [`PlanningStageHandlerTest`](../../../backend/src/test/java/dev/softwarefactory/planning/PlanningStageHandlerTest.java). The tests cover schema and traceability checks, exact preservation, unsupported blockers, missing snapshots, artifact writes, both provider request shapes, and retryable server errors.
- `cd frontend && npm run build` — Vite 7.3.0 production build passed.
- `git diff --check` — passed.
- Provider interactions in tests use stub model output and mocked HTTP; no live model call was made.

## Handoff and limits

E2B owns and registers the `PLAN` handler. It writes both `.factory/plan.json` and the deterministic OpenAPI 3.0.3 `.factory/api-contract.json` derived from that validated plan; E3A receives both artifacts before it writes tests, and E3B implementation agents share the same contract. The full generation workflow proceeds through the registered E3B implementation and E4 quality handlers. E2B does not display the plan in the UI or request a second user approval. The planner uses an MVP CRUD capability boundary and reports unsupported needs rather than implementing authentication, integrations, notifications, uploads, background jobs, multi-tenancy, or native mobile behavior.
