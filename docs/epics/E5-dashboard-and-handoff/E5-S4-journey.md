# E5-S4 journey — Generated project handoff

## The user's path

When the run reaches COMPLETED or FAILED, the run card adds a Generated project handoff section beneath its stage timeline and quality report. It states the terminal run outcome first. For a failed run with files, the message makes clear that the archive contains a partial project. If the run failed before any project files were created, the user sees that there is no project to download and no dead download action.

The handoff states the quality outcome separately from the workflow outcome. A report that says all checks passed is shown with its summary. Failed and NOT_RUN checks remain visible in the report above. If no final quality report exists, the handoff says NOT_REPORTED, so a completed workflow is not mistaken for passing quality checks. The user can expand the on-screen prerequisites and commands, or download a run-specific ZIP whose README repeats the same setup instructions and records the quality outcome.

The ZIP is created on demand from the exact workspace assigned to the run ID. It contains project files plus a generated root README with the application purpose, quality summary and per-check results, prerequisites (Java 21, Maven 3.9+, Node.js 20+ and npm), and commands to start Spring Boot and Vite. Existing project README content is retained under Project notes. Factory internals (`.factory`), Git metadata, dependency and build-output directories, secret environment files, and symlinks are omitted. Safe `.env.example` files remain available. Archive entry paths are normalized and checked so traversal names cannot be packaged.

The API only creates archives for terminal runs. `GET /api/runs/{runId}` includes an artifact descriptor with availability and file count; `GET /api/runs/{runId}/project.zip` returns the attachment for that same run. Unknown run IDs return not found, active runs return conflict, and terminal runs without project files return not found. The run ID resolves only to its direct workspace child beneath the configured output root, preventing downloads from crossing between projects.

## Implementation map

- Run-scoped packaging and generated README: `backend/src/main/java/dev/softwarefactory/runs/RunArtifactService.java`
- Existing workspace inspection without following workspace symlinks: `backend/src/main/java/dev/softwarefactory/runs/RunWorkspaceService.java`
- Artifact descriptor and ZIP download routes: `backend/src/main/java/dev/softwarefactory/runs/RunsController.java`
- Run progress handoff, quality outcome, download action, and local instructions: `frontend/src/App.jsx`
- Handoff and download styling: `frontend/src/requirements.css`
- Packaging, run scoping, statuses, archive contents, path and symlink protection: `backend/src/test/java/dev/softwarefactory/runs/RunArtifactServiceTest.java` and `RunsControllerTest.java`
- Handoff UI states: `frontend/src/App.test.jsx`

## Verification evidence

- `mvn -o -f backend/pom.xml -Dtest=RunArtifactServiceTest,RunsControllerTest,RunServiceTest,RunWorkspaceServiceTest test -q` — **9 backend tests passed**, covering completed and failed downloads, ZIP readability, per-run isolation, active and unknown run rejection, traversal and symlink exclusion, internal/cache/secret filtering, generated README instructions and quality outcome, response headers, and artifact metadata.
- `npm --prefix frontend run test -- --reporter=dot` — **16 UI tests passed**, including available and unavailable handoffs, failed partial-project messaging, download links, quality status, and displayed prerequisites/commands.
- `npm --prefix frontend run build` — Vite production build completed successfully.
