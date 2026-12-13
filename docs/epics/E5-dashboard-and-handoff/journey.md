# E5 — Dashboard and project handoff

## Outcome

E5 carries the user from a confirmed requirement draft through visible generation progress to a run-scoped download of the generated application. The UI keeps confirmation explicit, presents the workflow as sequential, and shows quality status independently from whether a project archive is available.

## End-to-end walkthrough

The user starts with an app idea and sees the requirement conversation rather than a large specification form. They exchange messages with the requirement-gatherer, watch the structured draft change beside the transcript, and can correct fields or return to the same session later. Once the draft is ready, they review its current revision and open questions. Chatting alone does not submit work: the user presses the explicit confirmation action to create the immutable requirement snapshot and start a run.

The run view gives the user a run ID and current state. A queued run is described as waiting for a worker; an active run highlights its current step in the Plan → Author tests → Set up workspace → Build backend → Build frontend → Run quality checks timeline. The UI refreshes active runs and stops polling after a terminal state. If loading fails, the user sees an error and retry action while the current progress remains visible.

At completion, the run card displays the terminal result and quality report. Backend, frontend, and integration checks each retain PASS, FAIL, or NOT_RUN; a generation failure before checks does not appear as a quality pass. Where project files exist, the user can download a ZIP scoped to that run. Its generated README records the quality outcome, prerequisites, and start commands. A failed run can still provide a partial project when files are available; an empty failed workspace does not show a dead download action.

## Story-by-story implementation

### E5-S1 — Requirements chat and draft review

`frontend/src/App.jsx` keeps conversation messages and the structured requirement draft as distinct views. The user can submit turns, inspect and edit draft fields, see assumptions and open questions, and resume a session. Loading and error states preserve the user's current input. The requirements API supplies the session transcript and draft state; the UI test suite exercises message flow, editing, resume, and error handling.

### E5-S2 — Final review and explicit confirmation

The review state presents the latest draft before submission. The confirm action calls the confirmation API and navigates to the resulting run; unresolved blocking questions prevent confirmation with actionable feedback. Confirmation and run creation are idempotent for a session revision, so duplicate clicks return the same run rather than creating duplicate generation work. This connects E1's confirmation gate to the run dashboard without allowing ordinary chat turns to start generation.

### E5-S3 — Generation progress and quality results

The run view consumes `GET /api/runs/{runId}` and displays the ordered stage lifecycle, current stage, safe failure summary, and final report. Polling continues while the run is active and stops at COMPLETED or FAILED. Expandable check details preserve command, exit code, evidence reference, and captured output without crowding the overview. The source of run and report fields is `backend/src/main/java/dev/softwarefactory/runs/RunService.java` and `QualityReportService.java`.

### E5-S4 — Generated project handoff

`RunArtifactService` inspects only the run's workspace and builds the archive on request. The controller exposes artifact availability and a run-specific ZIP route. The generated README includes quality outcome, setup prerequisites, and commands for the Spring Boot and Vite applications. Packaging omits factory metadata, build/dependency output, Git internals, secret environment files, and symlinks; archive paths are normalized. The UI distinguishes a complete project from a partial project after failure and indicates when no files are downloadable.

## Important implementation choices

- The user confirmation creates an immutable versioned input. UI submission safely resolves to that same run if confirmation already triggered creation.
- The dashboard presents stage order as a timeline, matching Temporal's sequential workflow and avoiding a false impression that one run's stages execute in parallel.
- Overall workflow status and quality status are separate. A failed run can have checks that were not run, while a completed workflow without a passing report is not labelled as quality-approved.
- Artifact downloads resolve from the run ID to its direct workspace child. Packaging filters internal and unsafe content and generates handoff instructions without rewriting the project's source README (its existing text is retained as Project notes).

## Failure and recovery paths

Conversation and draft errors remain visible without discarding the user's input. A failed confirmation explains unresolved requirements; repeated confirmation does not duplicate work. A transient run refresh error leaves the last known state on screen and offers retry. Terminal workflow failures identify the stage and safe summary, while the report keeps missing checks as NOT_RUN. ZIP requests for unknown runs return not found, active runs return conflict, and terminal runs without project files return not found. Failed runs with files can still be downloaded as partial projects.

## Verification trail

- `npm --prefix frontend run test -- --reporter=dot` — passed, 16 UI tests.
- `npm --prefix frontend run build` — passed, Vite production build.
- `mvn -o -f backend/pom.xml test -q` — 101 backend tests discovered; 99 passed and 2 could not pass in this sandbox because the generated-app HTTP integration checks need local TCP binds, which fail with `java.net.SocketException: Operation not permitted`. The failures are `GeneratedBackendMavenIntegrationTest.generatedCrudBackendRunsItsMigrationAndIntegrationSuite` and `IntegrationCheckRunnerTest.runsFrontendAndBackendThenExercisesContractCrudAndCleansUp`.
- `mvn -o -f backend/pom.xml '-Dtest=*,!GeneratedBackendMavenIntegrationTest,!IntegrationCheckRunnerTest' test -q` — passed, covering the rest of the backend suite, including run artifact packaging/controller tests and the added terminal failure-state regression.
- Story-level test evidence and maps are recorded in [E5-S1](E5-S1-journey.md), [E5-S2](E5-S2-journey.md), [E5-S3](E5-S3-journey.md), and [E5-S4](E5-S4-journey.md).

## Handoff and limits

E5 provides the user's entry, review, confirmation, progress, quality, and download path over E1–E4. The MVP persists application data in local H2 and writes generated projects under the configured local output root. The two HTTP integration checks still need execution in an environment that permits loopback TCP binding; their sandbox failures do not establish whether those checks pass outside this restricted environment.
