# Epics and stories

The epic folders below are the authoritative implementation backlog. Read the story file for the epic before starting its work. Story IDs are stable references for commits and discussion.

## `journey.md` specification

Each epic directory gets a `journey.md` only after every story in that epic is implemented and its acceptance criteria pass. The epic's completion criterion in `stories.md` is the trigger; do not create a placeholder or describe unfinished work as complete.

The document is a readable, evidence-based implementation walkthrough for a developer or reviewer who wants to understand what happens and how the epic was built. It should be vivid and concrete, but must not invent behavior, user dialogue, test results, or implementation details. Clearly label any limitation or dependency on another epic.

Use this structure, adapting the headings to fit the epic:

1. **Title and outcome:** identify the epic and the capability it delivers.
2. **End-to-end walkthrough:** follow a concrete scenario in chronological order, from the epic's entry condition to its completed outcome. Explain what the user or system observes at each important step.
3. **Story-by-story implementation:** include a subsection for every story ID. Describe the behavior implemented, how it connects to the other stories, and the key code/artifact locations. Do not skip stories that are internal or invisible to users.
4. **Important implementation choices:** explain relevant contracts, state transitions, persistence, agent/workflow boundaries, retries, or UI decisions, and why they matter to this journey.
5. **Failure and recovery paths:** show how meaningful errors, retries, conflicts, or terminal failures behave where the epic supports them.
6. **Verification trail:** list the checks actually run and their outcomes, linking to test files, reports, generated artifacts, or other evidence. Never claim a check passed if it was not run.
7. **Handoff and limits:** state what is ready for the next epic, what remains out of scope, and any known gaps that affect this epic's outcome.

Use links relative to the journey file for source files and artifacts. Keep the walkthrough grounded in actual behavior; distinguish a user-visible flow from internal implementation details, and explain the relationship between them in plain language.

| Epic | Outcome | Prerequisites |
|---|---|---|
| [E1 — Requirement conversation](E1-requirement-conversation/stories.md) | Gather, review, and explicitly confirm app requirements | None |
| [E8 — Pre-flight check](E8-pre-flight-check/stories.md) | Check complete app deliverability against verified generator capabilities and the current environment before planning or code generation | E1, E2A, E2B, E3B, E4, E5 |
| [E9 — Generated-app E2E verification](E9-generated-app-e2e/stories.md) ([journey](E9-generated-app-e2e/journey.md)) | Run feature-level browser journeys against the generated application and route failures into bounded backend/frontend repair | E3A, E3B, E4, E8 |
| [E2A — Factory orchestration](E2A-factory-orchestration/stories.md) | Run and observe a durable generation workflow | E1 |
| [E2B — Planning](E2B-planning/stories.md) | Turn confirmed requirements into a validated plan and API contract | E2A-S1 |
| [E3A — Test authoring](E3A-test-authoring/stories.md) | Write acceptance tests from the validated plan and API contract before implementation | E2B-S1 |
| [E3B — CRUD app generation](E3B-crud-app-generation/stories.md) | Generate a consistent Spring Boot/React CRUD app against the plan, contract, and tests | E2B, E3A |
| [E4 — Quality checks](E4-quality-checks/stories.md) | Execute tests, report results, and route failures back to E3B agents | E3A; E3B implementation for execution |
| [E5 — Dashboard and handoff](E5-dashboard-and-handoff/stories.md) | Provide the user-facing workflow and generated project handoff | E1, E2A, E4 |
| [E6 — Factory integration tests](E6-integration-tests/stories.md) | Verify real browser journeys across requirements, revisions, Temporal runs, quality results, and project downloads | E1–E5 |
| [E7 — Factory reset controls](E7-factory-reset-controls/stories.md) | Let a user clear the saved factory session and run pointer from this browser | E5-S1 |

## Delivery order, including the E8 gate

Complete E1 as a vertical slice first. Only the explicit confirmation action creates the immutable requirements snapshot consumed by later stages. The implemented E8 `PREFLIGHT` gate assesses that complete snapshot before planning and blocks the workflow unless the app has an evidence-backed implementation and verification path with the current capabilities and environment. Known unsupported capabilities are reported directly; other requests must pass a validated candidate plan and traceability checks. A blocked request does not create its generated-project workspace.

At runtime, E2A orchestrates the run and E8 checks deliverability before E2B validates and materializes the plan and API contract. E3A writes tests before E3B prepares the run workspace and its test harnesses, then backend-dev and frontend-dev implement the plan. E4 runs unit, integration, and generated-app browser E2E checks and forms a bounded feedback loop: failures return to the owning E3B agent, followed by rechecks until required criteria pass or the repair limit is reached. E9 makes the generated app's feature journeys part of that acceptance gate. Across runs, the default worker capacity is two concurrent generation activities; excess runs queue.

E6 runs the factory as a user would: Playwright drives the UI while the real API, Temporal service, and configured model execute the workflow. It verifies requirements persistence and the multi-revision handoff after E1–E5 are available. E8's browser matrix also exercises simple and complex supported requests through generated-app quality checks and browser interactions, and verifies that a very complex unsupported request is stopped before project setup.
