# E2 — Factory run orchestration

## Goal

Run the approved generation process through a Temporal workflow and expose each stage's status.

## Stories

- As a user, I can see the progress and outcome of the run created from my confirmed requirements.
- As the factory, I can persist workflow progress and retry a failed agent activity without losing the run's confirmed input.

## Acceptance criteria

- A run references one immutable confirmed requirements version.
- The workflow stages are planner → backend → frontend → tester, executed sequentially in the MVP.
- Each stage reports pending, running, completed, or failed, with a concise result or error.
- Transient activity failures use bounded retries; permanent failure leaves an inspectable failed run.
- Re-submitting the same confirmation does not accidentally create duplicate runs.
- LLM calls and filesystem/process work happen in activities, not in deterministic workflow code.

## Dependencies

E1.
