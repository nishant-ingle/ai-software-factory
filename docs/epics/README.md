# Epics and stories

The epic folders below are the authoritative implementation backlog. Read the story file for the epic before starting its work. Story IDs are stable references for commits and discussion.

| Epic | Outcome | Prerequisites |
|---|---|---|
| [E1 — Requirement conversation](E1-requirement-conversation/stories.md) | Gather, review, and explicitly confirm app requirements | None |
| [E2 — Factory orchestration](E2-factory-orchestration/stories.md) | Run and observe a durable generation workflow | E1 |
| [E2A — Planning](E2A-planning/stories.md) | Turn confirmed requirements into an approved plan and API contract | E2-S1 |
| [E2B — Test authoring](E2B-test-authoring/stories.md) | Write acceptance tests from the approved plan and API contract before implementation | E2A |
| [E3 — CRUD app generation](E3-crud-app-generation/stories.md) | Generate a consistent Spring Boot/React CRUD app against the plan, contract, and tests | E2A, E2B |
| [E4 — Quality checks](E4-quality-checks/stories.md) | Execute tests, report results, and route failures back to E3 agents | E2B; E3 implementation for execution |
| [E5 — Dashboard and handoff](E5-dashboard-and-handoff/stories.md) | Provide the user-facing workflow and generated project handoff | E1, E2, E4 |

## MVP delivery order

Complete E1 as a vertical slice first. The factory must not start planning or generation from a draft; only the explicit confirmation action creates the immutable requirements snapshot consumed by later stages. E2A creates the plan and API contract; E2B writes tests before E3 implementation begins. After backend-dev and frontend-dev implement the plan, E4 runs those tests and forms a bounded feedback loop: failures return to the owning E3 agent, followed by rechecks until required criteria pass or the repair limit is reached. Across runs, the default worker capacity is two concurrent generation activities; excess runs queue.
