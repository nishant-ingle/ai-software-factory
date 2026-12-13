# E5-S2 journey — Final review and explicit generation

## The user's path

When the requirement-gatherer and user have finished their back-and-forth, the user can inspect the complete draft in the review pane. Every current field is still editable. Below those controls, a distinct final requirements snapshot shows the exact draft version and its purpose, users, features, screens, entities and fields, authentication, constraints, assumptions, and open questions. This gives the user a readable last look at what the factory is about to build.

If the purpose is missing, open questions remain, or the user has unsaved edits, the action to start generation stays disabled and the review explains the specific next step. Once those blockers are cleared and edits are saved, the button clearly says “Confirm requirements and start generation.” Sending another chat message alone does not submit a run; only this explicit action calls the confirmation endpoint.

On confirmation, the UI submits the reviewed session version to `POST /api/requirements/{sessionId}/confirm`, followed by `POST /api/runs` for that same session/version. A synchronous in-flight guard and disabled busy state prevent repeated clicks from issuing duplicate requests. The backend also treats the confirmed session/version as the idempotency key: its unique run record means the automatic confirmation listener and the browser's run submission converge on one run.

When run submission succeeds, the UI stores the run ID, shows its current status, and provides a “View this run” link that lands on the generated run section. If confirmation succeeds but run submission fails, the UI refreshes the session into its confirmed state and shows the submission error. The user can retry run creation from that state; the backend returns the existing run if the first request already created it. The confirmed snapshot stays visible and read-only, with an option to create a revision.

## Implementation map

- Final review, confirmation, retry, and run link: `frontend/src/App.jsx`
- Final snapshot and blocker styling: `frontend/src/requirements.css`
- UI tests: `frontend/src/App.test.jsx`
- Confirmation and snapshot persistence: `backend/src/main/java/dev/softwarefactory/requirements/RequirementsController.java`
- Idempotent run creation keyed by confirmed session/version: `backend/src/main/java/dev/softwarefactory/runs/RunService.java` and its database uniqueness constraint

## Verification evidence

- `npm --prefix frontend run test` — **9 UI tests passed**, including blocked/unblocked confirmation, no implicit run submission, final snapshot rendering, double-click protection, successful run link and stored run ID, and retry after a run submission error.
- `npm --prefix frontend run build` — Vite production build completed successfully.
- Existing backend tests document idempotent confirmation and run creation in `backend/src/test/java/dev/softwarefactory/requirements/RequirementsApiTest.java` and `backend/src/test/java/dev/softwarefactory/runs/RunServiceTest.java`.
