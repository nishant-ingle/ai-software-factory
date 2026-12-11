# Epics

## MVP delivery order

| Order | Epic | Outcome | Depends on |
|---|---|---|---|
| E1 | Requirement conversation and confirmation | A user can clarify an idea in chat, review a structured requirement draft, and explicitly submit it | — |
| E2 | Factory run orchestration | A confirmed requirement version starts a visible, resumable Temporal workflow | E1 |
| E3 | CRUD application planning and generation | Agents produce a consistent Spring Boot/React application from one approved plan | E2 |
| E4 | Quality checks and repair | The generated application is built and tested, with actionable results visible to the user | E3 |
| E5 | Factory dashboard and project handoff | Users can inspect runs and retrieve the generated project | E2, E4 |

Each epic has a concise MVP scope and acceptance criteria. Deliver E1 as a complete vertical slice before broadening agent autonomy.
