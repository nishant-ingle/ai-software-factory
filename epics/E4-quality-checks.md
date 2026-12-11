# E4 — Quality checks and repair

## Goal

Check that generated applications build and meet their basic acceptance criteria, then give the agents a bounded chance to repair failures.

## Stories

- As a user, I can tell whether the generated app builds and its tests pass.
- As the factory, I can give relevant failures back to the responsible agent for a limited repair attempt.

## Acceptance criteria

- The factory runs backend and frontend build/test commands in the run workspace.
- Results, logs, and failed checks are attached to the run.
- A failed check can trigger a bounded repair attempt; the factory does not retry indefinitely.
- The final outcome clearly distinguishes passed, failed, and not-run checks.

## Dependencies

E3.
