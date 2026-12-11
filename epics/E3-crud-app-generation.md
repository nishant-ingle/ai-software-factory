# E3 — CRUD application planning and generation

## Goal

Generate a small, runnable full-stack CRUD app from confirmed requirements using a fixed project template and narrow agent roles.

## Stories

- As a user, I get an implementation plan based on my confirmed requirements.
- As a user, I get a Spring Boot backend and React frontend implementing the approved plan.
- As the factory, I can keep generated files isolated for each run.

## Acceptance criteria

- The planner produces a structured plan covering entities, fields, screens, API operations, and acceptance criteria.
- Backend and frontend agents consume the same approved plan and API contract.
- Agents operate only in the current run's workspace and report changed paths and outcomes.
- The MVP targets a CRUD application with a small number of user-defined entities and standard list/create/edit/delete flows.
- Generated projects include local run instructions and required configuration without embedded secrets.

## Dependencies

E2.
