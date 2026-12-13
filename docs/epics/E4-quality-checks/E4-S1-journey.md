# E4-S1 — Backend and frontend check journey

## Outcome

After the backend and frontend generation stages finish, the quality stage runs their own test commands in the isolated run workspace. The result appears on the run detail response and, while the run is being viewed, in the UI.

## Walkthrough

The Temporal workflow reaches `QUALITY`. `QualityStageHandler` checks for the generated `backend/` and `frontend/` directories, then runs `mvn -B test` and `npm run test:run` respectively. A missing directory is recorded as `NOT_RUN`; a command that exits nonzero or exceeds the configured timeout is `FAIL`; a zero exit is `PASS`.

For every command, the handler records its name, stage, command line, status, exit code, duration, summary, and bounded output in `.factory/quality-checks.json`. The workflow receives a concise quality summary and uses it to complete or fail the quality stage. The run detail API reads the evidence from the run's workspace and returns it as `qualityChecks`. The frontend refreshes the active run and displays a short result line with expandable command and log details.

## Implementation notes

- [`QualityStageHandler.java`](../../../backend/src/main/java/dev/softwarefactory/runs/QualityStageHandler.java) selects the fixed generated-project commands and persists the evidence file.
- [`CommandCheckRunner.java`](../../../backend/src/main/java/dev/softwarefactory/runs/CommandCheckRunner.java) enforces a timeout, captures bounded output, and classifies results.
- [`RunService.java`](../../../backend/src/main/java/dev/softwarefactory/runs/RunService.java) attaches available check results to the run detail response.
- [`App.jsx`](../../../frontend/src/App.jsx) and [`requirements.css`](../../../frontend/src/requirements.css) present concise results and expandable logs.

## Verification trail

- `mvn -q -f backend/pom.xml -Dtest=CommandCheckRunnerTest,RunServiceTest test` — passed.
- `npm --prefix frontend run build` — passed.

The broader backend test suite was not used as E4-S1 verification; its existing generated-project integration test requires additional local service permissions and is outside this focused check.

## Handoff and limits

E4-S1 provides build/test command evidence. It does not yet verify that the generated frontend can complete CRUD operations against its generated backend; that integration journey belongs to E4-S2.
