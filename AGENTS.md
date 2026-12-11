# Repository instructions

## Project

This repository contains the AI Software Factory: a Spring Boot and React application that gathers and confirms requirements, then coordinates agents to generate a CRUD application.

## Working agreements

- Treat user-confirmed requirements as the source of truth for a generation run.
- Never start code-generation work from an unconfirmed draft.
- Keep agent roles narrow and their inputs/outputs explicit.
- Keep generated project files isolated per run.
- Prefer the smallest implementation that supports the documented MVP flow.
- Record meaningful requirement or architecture changes in versioned artifacts; do not silently rewrite confirmed input.

## MVP sequence

Requirement gathering and confirmation → planning → backend → frontend → tests → present results.

The requirement-gatherer owns the conversation and draft requirements. The planner and implementation agents only receive a confirmed requirements version.
