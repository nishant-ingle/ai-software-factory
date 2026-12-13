# E4-S3 — Bounded targeted repair journey

## Outcome

When quality checks fail with an assigned owner, Temporal passes the failed criterion and bounded check output to the matching backend-dev or frontend-dev stage, records the repair and its result, and reruns the quality stage.

## Walkthrough

After implementation, the QUALITY stage runs backend, frontend, and integration checks. If any required check fails, the quality handler returns a failure summary, failed criterion, and owner when the finding is uniquely attributable. The workflow rejects ownerless failures rather than assigning them by guess.

If the run still has repair budget, Temporal records a RUNNING repair entry before dispatch. It invokes only the selected E3B developer stage and sends the quality finding as that stage's repair context. Backend and frontend generation handlers pass the context to their respective agents along with the existing generated files and contract. The response is validated and built using their existing bounded generation behavior.

The workflow records the repair as COMPLETED when the owner stage succeeds, or FAILED if that activity throws or returns a failed stage result. It then starts another QUALITY attempt. Each repair and quality attempt is separately visible in persistent run history. The max-repairs setting bounds the loop; once exhausted, the workflow fails with the last unresolved check summary and does not start another agent attempt.

## Story implementation

- GenerationWorkflowImpl.java routes failures, enforces the configured repair count, records outcomes, and schedules each quality recheck.
- GenerationActivities.java and GenerationActivitiesImpl.java persist repair start/completion/failure records with redacted input and outcome summaries.
- RunService.java includes repair history in run details; App.jsx renders attempt owner, status, failed criterion, finding, and result.
- GenerationWorkflowTest.java verifies backend and frontend routing, repair context, rechecks, and the repair limit; GenerationActivitiesImplTest.java verifies durable persistence and secret redaction.

## Verification trail

- The targeted Temporal workflow and activity persistence tests pass.
- The integration check from E4-S2 remains the quality activity used after each repair.

## Handoff and limits

This story records and bounds repairs. E4-S4 owns the explicit decision model for accept/repair/fail and the handling of ambiguous or unassigned check failures.
