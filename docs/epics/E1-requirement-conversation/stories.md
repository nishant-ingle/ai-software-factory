# E1 — Requirement conversation and confirmation

## Epic outcome

The user and requirement-gatherer turn an initial app idea into a reviewable specification. The user explicitly confirms it before any build work begins.

## Epic completion acceptance criterion

After all E1 stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented, how the stories connect into the user experience, and point to the relevant screens, APIs, persistence, and verification evidence. Describe implemented behavior accurately; do not create this file before E1 is complete.

### E1-S1 — Start and resume a requirements conversation

**Story:** As a user, I can describe an app in my own words, answer follow-up questions, and resume the conversation later.

**Prerequisites:** None. **Features:** Create a requirements session from the initial prompt; persist user/agent messages; load conversation history and draft on revisit. **Steps:** Define session/message persistence → expose create/read/message endpoints → connect chat UI → verify restart/resume behavior.

**Acceptance criteria:** A new prompt creates one draft session; each turn is saved; reopening the session restores transcript and latest draft; failures are shown without losing the user's submitted message; session status is visibly `Draft`.

**Unit/integration tests:** Session creation and ownership; message ordering; persistence across service reload using repository integration test; duplicate request handling where applicable; API validation for empty/oversized messages.

**UI/UX:** Familiar chat layout, clear loading/error state, preserved composer text on failure, keyboard submit, accessible labels, visible draft status. Keep the requirements summary available beside or below the conversation.

**Implementation note:** The session/message store uses the local persistent H2 database by default; clients resume by session ID.

### E1-S2 — Ask clarifying questions and maintain a structured draft

**Story:** As a user, I can answer focused questions and see the requirement-gatherer update its understanding.

**Prerequisites:** E1-S1. **Features:** Gather purpose, users/roles, entities/fields, workflows, screens, auth needs, constraints; record open questions and assumptions separately. **Steps:** Define draft schema → implement requirement-gatherer prompt/profile and model adapter → validate structured response → persist each draft revision → render draft summary.

**Acceptance criteria:** Agent asks about material ambiguities; it does not invent important requirements silently; draft distinguishes confirmed facts, assumptions, and unanswered questions; each reply refreshes the visible draft; malformed model output is handled without corrupting the last valid draft.

**Unit/integration tests:** Schema validation; merge/update behavior preserves prior answers; model adapter contract with stubbed responses; malformed and incomplete response handling; prompt includes current draft and recent conversation context.

**UI/UX:** Transcript and structured draft are visually distinct; changed fields are easy to spot; open questions and assumptions have labels; provide “I don't know” as a valid response where applicable.

**Implementation note:** The requirement-gatherer is configured through `LLM_PROVIDER`, `LLM_MODEL`, `OLLAMA_BASE_URL`, `OPENAI_API_BASE`, and `OPENAI_API_KEY`. It must return a validated JSON response containing the next assistant turn and full draft.

### E1-S3 — Review and edit the requirements draft

**Story:** As a user, I can review and correct the consolidated requirements before submission.

**Prerequisites:** E1-S2. **Features:** Editable user-stated requirements; return to chat for clarification; validate required information; show unresolved items; infer the data model from the conversation. **Steps:** Define editable user requirement fields and validation → add draft update endpoint → connect inline/form edits → preserve the gatherer's inferred data model when user-editable draft fields are saved.

**Acceptance criteria:** User edits to app name, purpose, users, features, screens, authentication, constraints, assumptions, and open questions persist; editing a field does not erase unrelated fields or the inferred data model; entity and field definitions are not editable UI/API inputs; the gatherer infers them from the conversation and the review shows them as a read-only inferred data model; unresolved questions remain visible; user can continue chat after editing; the draft can be reviewed even if optional details remain unknown.

**Unit/integration tests:** Field-level validation; partial update preservation; concurrent/stale draft version rejection or safe conflict response; persistence of edits.

**UI/UX:** Review is scannable by sections; use plain language; mark required, optional, assumed, and unanswered items; provide a clear path back to chat; preserve edits when navigating within the session.

**Implementation note:** Draft writes use an expected version; stale edits return a conflict for reload instead of overwriting newer chat updates.

### E1-S4 — Explicitly confirm and submit requirements

**Story:** As a user, I can explicitly confirm the final requirements and submit them to start app generation.

**Prerequisites:** E1-S3. **Features:** Explicit confirmation control; immutable versioned snapshot; idempotent submission; visible submitted state. **Steps:** Define confirmation API and snapshot model → validate session/version/status → atomically save snapshot and emit a confirmed-submission event/request → allow orchestration to create the run → display run link/status.

**Acceptance criteria:** Only explicit UI confirmation submits; chat text cannot trigger it; unconfirmed drafts cannot start planner/build agents; snapshot records exact draft version; repeated request for same confirmation does not create duplicate runs; later edits require a new confirmation; unresolved blocking requirements prevent submission with explanation.

**Unit/integration tests:** Reject unconfirmed submit; snapshot immutability; idempotency; double-click/concurrent submit yields one run; post-confirmation edit creates a new draft version; confirm does not accept stale draft version.

**UI/UX:** Confirmation action is distinct and names the consequence (“Confirm requirements and start generation”); show a final review/confirmation step; disable while submitting; provide clear success/error feedback and run navigation.

**Implementation note:** E1 writes the immutable snapshot and a unique confirmed-submission record atomically. E2A consumes that record to start the Temporal workflow; repeat confirmation returns the existing submission.
