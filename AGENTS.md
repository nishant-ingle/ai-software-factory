# Repository instructions

## Project

This repository contains the AI Software Factory: a Spring Boot and React application that gathers and confirms requirements, then coordinates agents to generate a CRUD application.

## Working agreements

- Treat user-confirmed requirements as the source of truth for a generation run.
- Never start code-generation work from an unconfirmed draft.
- Keep agent roles narrow and their inputs/outputs explicit.
- Keep generated project files isolated per run.
- Enforce a default maximum of two concurrent generation activities across runs; keep each individual run's stages sequential.
- Prefer the smallest implementation that supports the documented MVP flow.
- Record meaningful requirement or architecture changes in versioned artifacts; do not silently rewrite confirmed input.

## Agent instruction files

- This root `AGENTS.md` is the shared instruction file for work in this repository. A separate `AGENTS.md` for every agent is not required.
- Role-specific guidance may live in `agents/<role>/AGENTS.md` when a role needs distinct responsibilities, boundaries, or completion criteria. These files are agent profiles, not a requirement imposed by the file name.
- The factory runtime must explicitly load the selected role profile and combine it with these shared instructions. Do not rely on an LLM runtime discovering nested files automatically.
- Keep common conventions here; avoid copying them into each role profile. Keep role-specific behavior in that role's profile.
- The requirement-gatherer is special: it can receive an unconfirmed user brief and gather requirements. All planning and implementation agents must receive only an explicitly confirmed requirements snapshot.

## MVP sequence

Requirement gathering and confirmation → planning/API contract → tester writes tests → backend-dev → frontend-dev → tester runs checks → bounded repair loop → present results.

E8 implements the pre-flight deliverability gate immediately after confirmation and before planning. Its authoritative specification is `docs/epics/E8-pre-flight-check/stories.md`. Every new or changed capability must have an evidence-backed catalog mapping and verification path before pre-flight may mark it ready. Extend the readiness regression suite when a genuine capability gap is found after a green decision; fix code defects with build or quality regressions without broadly rejecting that capability.

The requirement-gatherer owns the conversation and draft requirements. The planner and implementation agents only receive a confirmed requirements version.

Follow test-first sequencing: the tester derives tests from the validated plan and API contract before implementation agents start. Backend-dev and frontend-dev implement against those tests. The tester then runs the checks and reports evidence; only the tester/quality workflow decides acceptance.

E9 specifies generated-app E2E verification in `docs/epics/E9-generated-app-e2e/stories.md`. Every app's authored Playwright suite must run against the generated backend and frontend, including feature happy paths, relevant negative paths, and multi-step journeys. A run cannot complete while these tests fail; route evidenced backend or frontend defects through the existing bounded repair loop, and keep infrastructure failures distinct.

The concurrency limit is worker capacity, not a cap on submissions or workflow records. Additional confirmed runs may queue and must not share run workspaces.

## Backlog location and use

- The authoritative epic and story backlog is under `docs/epics/`.
- Before implementing a story, read `docs/epics/README.md` and the relevant `docs/epics/<epic-id>-*/stories.md` file. Follow its prerequisites, scope, acceptance criteria, implementation steps, tests, and UI/UX notes.
- Treat these paths as explicit repository guidance. Do not rely on an LLM inferring the backlog location from a README link.
- If implementation reveals a mismatch, update the story spec alongside the code change so the documented contract stays current.
