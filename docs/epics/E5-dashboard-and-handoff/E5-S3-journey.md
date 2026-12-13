# E5-S3 journey — Generation progress and quality results

## The user's path

After starting generation, the user opens “View generation run” and lands on the run section. The run ID and current overall status are visible first. While the workflow is queued, the view says it is waiting for a worker; once a stage begins, the message names that stage so the user can tell where work is happening.

Below the status, one vertical timeline lays out the workflow in its actual order: Plan, Author tests, Set up workspace, Build backend, Build frontend, and Run quality checks. Completed stages show a check mark, the active stage is highlighted, upcoming stages remain pending, and failures are marked in place. The ordered list communicates a sequential workflow rather than suggesting that these stages run in parallel. Each refresh reads `GET /api/runs/{runId}`; active runs poll every two seconds, while a temporary API error is shown to the user and retried after a longer delay. The user can also refresh an active run manually. Once the API reports COMPLETED or FAILED, automatic polling stops.

When a run completes, its terminal status and any final quality report appear at the top of the run card. Each required quality check has its own visible status: PASS, FAIL, or NOT_RUN. The report summary and unresolved failures explain the overall result. For a failed run, the card identifies the failing stage and displays the safe error summary returned by the API. This also covers failures before quality checks ran: those checks remain NOT_RUN instead of appearing successful. Individual check details include the stage, command, exit code, evidence reference, and captured output inside expandable panels, keeping the overview readable while retaining useful debugging evidence.

If run details cannot be loaded on the first request, a loading message is shown, followed by an accessible error and a retry action. If an active run's refresh fails, the current status remains visible while the error is surfaced and polling retries. Run status and error feedback use status and alert roles for assistive technology.

## Implementation map

- Run detail card, polling lifecycle, timeline, terminal and error states: `frontend/src/App.jsx`
- Timeline and quality result styling: `frontend/src/requirements.css`
- UI tests: `frontend/src/App.test.jsx`
- Run detail response fields (run, ordered stages, quality checks, quality report): `backend/src/main/java/dev/softwarefactory/runs/RunService.java`
- Stage lifecycle and safe terminal errors: `backend/src/main/java/dev/softwarefactory/runs/GenerationActivitiesImpl.java`
- Required checks and NOT_RUN classification: `backend/src/main/java/dev/softwarefactory/runs/QualityReportService.java`

## Verification evidence

- `npm --prefix frontend run test` — **13 UI tests passed**, including ordered stage status rendering, active-run polling, terminal polling stop, completed and failed views, PASS/FAIL/NOT_RUN distinction, expandable logs, loading state, and API error recovery.
- `npm --prefix frontend run build` — Vite production build completed successfully.
