# E4-S4 — Quality acceptance decision journey

## Outcome

Every quality attempt now produces an explicit, durable decision: ACCEPTED, REPAIR_REQUIRED, REPAIR_LIMIT_REACHED, or REVIEW_REQUIRED. The workflow dispatches a developer only for a clear owner while repair budget remains.

## Walkthrough

When the QUALITY stage returns, QualityDecisionEvaluator considers its result, the number of completed repair attempts, and the configured maximum. Passing evidence yields ACCEPTED. A failing result with a backend or frontend owner and remaining budget yields REPAIR_REQUIRED. An unknown, mixed, or otherwise ambiguous owner yields REVIEW_REQUIRED. An assigned failure after the budget is consumed yields REPAIR_LIMIT_REACHED.

The workflow writes the decision to Temporal-backed activity history and the generation_quality_decision table, keyed by run and quality attempt. ACCEPTED completes the run. REPAIR_REQUIRED routes the failed criterion and bounded diagnostic output to its owning developer and returns to QUALITY after repair. REVIEW_REQUIRED and REPAIR_LIMIT_REACHED fail the run without arbitrary assignment or another repair attempt.

QualityStageHandler assigns findings only when all failed checks point to the same developer-owned area. Integration failures and mixed-owner findings remain unassigned for review. Run details return the ordered decision trail, and the UI presents each decision with its owner and reason.

## Story implementation

- QualityDecisionEvaluator.java defines the pure accept/repair/limit/review decision policy.
- GenerationWorkflowImpl.java applies and records each decision before changing run state or dispatching a repair.
- GenerationActivitiesImpl.java persists idempotent per-attempt decision records; schema.sql defines their durable table.
- RunService.java includes decisions in the run response; App.jsx renders the decision trail.
- QualityDecisionEvaluatorTest.java, GenerationWorkflowTest.java, and GenerationActivitiesImplTest.java cover branches, routing, replay, unassigned findings, limits, and persistence.

## Verification trail

- Targeted E4-S4 evaluator, Temporal workflow, activity persistence, and run API tests passed.
- npm --prefix frontend run build passed.
- git diff --check passed.

## Handoff and limits

This decision story governs whether to accept, repair, stop for review, or fail at the limit. E4-S5 will aggregate the decisions, checks, repairs, and remaining failures into the final user-facing quality report.
