# E1 journey — From idea to confirmed requirements

This walkthrough follows one person from the first rough app idea to a requirements version the factory can safely hand to E2A orchestration. E1 leaves the person in control: the gatherer can ask and organize, but only an explicit confirmation saves a snapshot for generation.

## End-to-end walkthrough

## The first sentence becomes a saved conversation

The user opens the factory and sees one clear invitation: describe the app in their own words. They enter a prompt such as, “I want a small app to keep track of the books I’ve read,” and start the conversation. The React screen keeps the prompt in the composer while the request is in flight. If the API or model call fails, it displays an error and leaves the text available to retry.

The browser sends the prompt to `POST /api/requirements`. The Spring Boot API asks the requirement-gatherer for the first conversational response and a structured draft. Once that succeeds, `RequirementWriteService` creates a `DRAFT` session and writes the opening user and assistant messages together. The session contains a UUID, timestamps, version number, status, and serialized draft. The response includes the session and ordered transcript; the UI saves the session ID in local storage and shows the chat beside the requirements summary.

The session, messages, draft, and eventual confirmation records live in the local H2 database. The default file database is under `backend/data/`, so the conversation remains available after the browser or API is restarted. On reload, the UI reads the stored session ID and calls `GET /api/requirements/{id}` to restore its status, messages, and latest draft. If the API is temporarily unavailable, it shows a resume error and preserves the ID so reloading can retry.

Relevant implementation: [RequirementsController.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementsController.java), [RequirementWriteService.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementWriteService.java), [schema.sql](../../../backend/src/main/resources/schema.sql), [App.jsx](../../../frontend/src/App.jsx).

## The gatherer asks, listens, and maintains a draft

The opening response is not a fixed script. `RequirementGatherer` sends the initial idea to the configured model, with a system instruction to conduct a focused requirements interview rather than design the implementation. It asks one or two questions at a time and organizes what it learns into app name, purpose, users, entities and fields, features, screens, authentication, constraints, assumptions, and open questions.

For each reply, the browser posts the new text to `POST /api/requirements/{id}/messages`. The API reads the existing draft and ordered transcript, then includes both along with the new answer in the model request. This gives the gatherer conversational context while reminding it to preserve prior answers. The model must return both a reply and a complete structured draft. The adapter checks the response shape before it can be saved. If the provider is unavailable or its output is malformed, the API returns a gateway error; it does not replace the last valid draft or append a partial turn, and the reply remains in the UI for retry.

The adapter supports Ollama's `/api/chat` JSON mode and the OpenAI-compatible `/chat/completions` route. Provider, model, base URLs, and OpenAI key come from environment configuration. A successful turn increments the draft version and stores the user and assistant messages together. The UI refreshes both the transcript and summary so the person can see the assistant's updated understanding. Assumptions and unanswered questions have their own labeled fields; “I don't know” can be recorded without pretending it is a confirmed fact.

Relevant implementation: [RequirementGatherer.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementGatherer.java), [RequirementApiErrors.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementApiErrors.java), [application.yml](../../../backend/src/main/resources/application.yml).

## The user edits the draft they will actually submit

As the conversation takes shape, the right side of the screen remains a structured review panel. The user can correct the app name or purpose, adjust users, features, screens, constraints, assumptions, open questions, authentication, and entity fields. Chat and summary stay visually distinct, and the person can continue the conversation after saving an edit.

Saving sends only the edited draft fields and the version that was displayed to `PUT /api/requirements/{id}/draft`. The API merges the supplied fields into the stored draft, so a change to the app name does not erase the purpose or other unanswered details. It rejects a blank purpose and checks the expected version again during the database update. If a conversation turn or another edit has advanced the session meanwhile, the stale write receives a conflict instead of overwriting newer information. The UI reports the error so the person can reload the current version and review it.

The save button stays disabled until the form has unsaved changes. Open questions and assumptions remain visible in the review panel, and the confirmation action is disabled until edits are saved and open questions are resolved.

Relevant implementation: draft update route in [RequirementsController.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementsController.java); editor and save flow in [App.jsx](../../../frontend/src/App.jsx).

## Explicit confirmation creates the E2A handoff

When the user is satisfied, they review the consolidated draft and deliberately choose **Confirm requirements and start generation**. Chat text alone never confirms anything. The button is disabled while a save is pending, when the purpose is blank, when there are unresolved questions, or while local edits have not been saved.

The UI posts the displayed draft version to `POST /api/requirements/{id}/confirm`. The API verifies that the version is still current, the session is still a draft, the purpose is present, and no open questions remain. In one transaction it changes the session to `CONFIRMED`, copies that exact version into `requirement_snapshot`, and creates the unique `confirmed_submission` handoff record. The unique session/version constraint prevents the same confirmed requirements from creating duplicate submissions.

After the confirmation transaction commits, E2A's listener consumes the durable submission and creates or resumes its idempotent run. The browser also calls `POST /api/runs` and receives that same run, then shows its ID and current status while locking the confirmed requirements. Repeating confirmation with the same version returns the existing snapshot and submission; repeated run submission returns the existing run. A stale version is rejected. If the user later needs changes, **Create a revision** creates a separate draft session seeded from the confirmed requirements; edits to that draft cannot change the prior snapshot or run.

E1 owns the requirements boundary: it validates the explicit confirmation and writes the immutable snapshot plus unique submission record atomically. E2A owns what happens after that commit: it starts the durable Temporal workflow from the confirmed version. E5 now shows the run ID, ordered stage progress, quality report, and available project handoff. E2B creates the validated plan artifact and E3A writes tests before implementation; E3B generates the app and E4 runs quality checks before the final E5 result is shown.

Relevant implementation: confirmation, snapshot, submission, and revision routes in [RequirementsController.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementsController.java); tables in [schema.sql](../../../backend/src/main/resources/schema.sql); confirmation and revision UI in [App.jsx](../../../frontend/src/App.jsx).

## Story-by-story implementation

### E1-S1 — Start and resume a requirements conversation

`POST /api/requirements` creates a draft conversation only after the gatherer returns a valid opening response. The UI persists the session ID and reloads the transcript and draft through `GET /api/requirements/{id}`. The relevant persistence and screen paths are [RequirementWriteService.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementWriteService.java), [schema.sql](../../../backend/src/main/resources/schema.sql), and [App.jsx](../../../frontend/src/App.jsx).

### E1-S2 — Ask clarifying questions and maintain a structured draft

Each user turn is combined with the prior transcript and draft before the gatherer is called. A successful response saves both sides of the turn and the updated version together; malformed output or a provider error leaves the previous valid draft intact. The model boundary is implemented in [RequirementGatherer.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementGatherer.java) and the turn is persisted through [RequirementWriteService.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementWriteService.java).

### E1-S3 — Review and edit the requirements draft

The review panel exposes the structured fields for direct correction. Draft updates merge only submitted fields and use the displayed version to reject stale edits, preserving information the user did not change. The API behavior is in [RequirementsController.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementsController.java); the editor is in [App.jsx](../../../frontend/src/App.jsx).

### E1-S4 — Explicitly confirm and submit requirements

Confirmation requires a current, complete draft with no open questions. One transaction locks the session, records the confirmed snapshot, and creates the unique submission consumed by E2A. A revision creates a new draft and does not mutate the confirmed version. The boundary and database records are in [RequirementsController.java](../../../backend/src/main/java/dev/softwarefactory/requirements/RequirementsController.java) and [schema.sql](../../../backend/src/main/resources/schema.sql); the confirmation and revision actions are in [App.jsx](../../../frontend/src/App.jsx).

## Important implementation choices

The model returns both conversational text and a complete structured draft, so a saved turn always has a response the user can read and a consistent summary to review. Draft versioning protects against a slow or stale browser update replacing newer conversation state. Confirmation writes the immutable snapshot and unique E2A submission atomically, making the confirmation action the durable boundary between requirement gathering and generation.

## Failure and recovery paths

If the model provider fails or returns an invalid draft, the API reports an error without saving a partial conversation turn; the browser retains the reply text for retry. A stale draft update or confirmation returns a conflict so the user can reload the current version. If the browser reloads while the API is unavailable, the saved session ID remains available for a later resume attempt. Repeating confirmation for the same version and resubmitting its run are idempotent. A confirmed session that needs edits can be continued through a separate revision draft.

## Verification trail

The E1 backend tests exercise session creation and resume, blank-prompt validation, persisted chat turns and version increments, partial draft updates that preserve untouched fields, stale-version conflicts, unresolved-question blocking, confirmation idempotency, confirmation-version conflicts, and revision creation. The model adapter tests use stubbed HTTP responses to check the Ollama and OpenAI request shapes and reject malformed drafts. A file-backed H2 test closes and reopens the database, constructs a fresh controller, and verifies that the session and opening transcript remain available.

The checks run during E1 completion were `mvn -o test -q` (10 tests passed) and `npm run build` (Vite production build succeeded). Provider calls in the adapter tests are mocked; those tests verify the request/response contract without making live model calls.

## Handoff and limits

E1 hands E2A a durable submission tied to an immutable requirements snapshot. E2A is responsible for starting and observing the Temporal run; planning, test authoring, app generation, quality checks, and project handoff belong to later epics. E1 does not validate whether every requested capability can be generated; the current E2B planner reports unsupported or blocking requirements during planning. The planned E8 epic adds this deliverability gate before planning.
