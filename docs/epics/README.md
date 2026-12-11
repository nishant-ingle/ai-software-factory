# Epics and stories

The epic folders below are the authoritative implementation backlog. Read the story file for the epic before starting its work. Story IDs are stable references for commits and discussion.

| Epic | Outcome | Prerequisites |
|---|---|---|
| [E1 — Requirement conversation](E1-requirement-conversation/stories.md) | Gather, review, and explicitly confirm app requirements | None |
| [E2 — Factory orchestration](E2-factory-orchestration/stories.md) | Run and observe a durable generation workflow | E1 |
| [E3 — CRUD app generation](E3-crud-app-generation/stories.md) | Generate a consistent Spring Boot/React CRUD app | E2 |
| [E4 — Quality checks](E4-quality-checks/stories.md) | Write tests from the plan before implementation, then validate, report, and route failures back to E3 agents | E2 plan/API contract; E3 implementation for execution |
| [E5 — Dashboard and handoff](E5-dashboard-and-handoff/stories.md) | Provide the user-facing workflow and generated project handoff | E1, E2, E4 |

## MVP delivery order

Complete E1 as a vertical slice first. The factory must not start planning or generation from a draft; only the explicit confirmation action creates the immutable requirements snapshot consumed by later stages. After planning defines the API contract, E4 writes tests before E3 implementation begins. After backend-dev and frontend-dev implement the plan, E4 runs those tests and forms a bounded feedback loop: failures return to the owning E3 agent, followed by rechecks until required criteria pass or the repair limit is reached. Across runs, the default worker capacity is two concurrent generation activities; excess runs queue.
