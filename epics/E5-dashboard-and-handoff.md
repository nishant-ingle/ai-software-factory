# E5 — Factory dashboard and project handoff

## Goal

Give users a clear place to continue requirement gathering, confirm requirements, follow generation, and retrieve results.

## Stories

- As a user, I can see my requirement chat and current draft together.
- As a user, I can review and confirm the requirements before submission.
- As a user, I can follow generation progress and inspect the final checks.
- As a user, I can download or access the generated project when available.

## Acceptance criteria

- The React UI supports chat, draft review/editing, and an explicit confirm-and-submit action.
- The submit control is unavailable until a reviewable draft exists; it clearly indicates whether unresolved questions remain.
- The UI shows run stages and their statuses after submission.
- On completion, the UI presents the project files and quality-check summary; on failure, it presents the failed stage and useful details.

## Dependencies

E1, E2, E4.
