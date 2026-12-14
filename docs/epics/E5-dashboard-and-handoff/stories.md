# E5 — Dashboard and project handoff

## Epic outcome

The React UI lets the user create and confirm a requirements draft, follow generation, and retrieve the result.

## Epic completion acceptance criterion

After all E5 stories are implemented and their acceptance criteria pass, create `journey.md` in this directory, following the [shared journey specification](../README.md#journeymd-specification). It must give a detailed, vivid walkthrough of how each story was implemented from the user's perspective, following requirements review through run tracking and project handoff, and point to relevant screens, APIs, and verification evidence. Describe implemented behavior accurately; do not create this file before E5 is complete.

### E5-S1 — Build the requirements chat and draft review screen

**Story:** As a user, I can chat with the requirement-gatherer and review/edit the structured draft in the same session.

**Prerequisites:** E1-S1, E1-S2, E1-S3. **Features:** Chat transcript/composer; draft panel; open questions/assumptions; editing; resume. **Steps:** Implement session routes → connect chat and draft APIs → handle loading/errors → support responsive layout and accessibility.

**Acceptance criteria:** User can send/receive turns, inspect and edit draft, and resume; transcript and draft remain distinct; errors preserve user input; UI reflects draft revisions.

**Unit/UI tests:** Message rendering; draft section rendering; edit behavior; loading/error/empty states; keyboard and accessibility checks; end-to-end resume scenario.

**UI/UX:** Chat and review pane may stack on narrow screens; keep draft status visible; distinguish assumptions and open questions; avoid an overwhelming form before the conversation.

### E5-S2 — Add final review and explicit confirmation action

**Story:** As a user, I can review a final requirements snapshot and consciously start generation.

**Prerequisites:** E1-S4, E5-S1. **Features:** Final review state; explicit confirm-and-submit; pending/success/error feedback. **Steps:** Add review summary → wire confirmation endpoint → handle idempotent response → navigate to run view.

**Acceptance criteria:** No generation starts from chat alone; only explicit action submits; blocking unresolved fields explain what needs attention; double clicks do not create duplicate runs; success links to run.

**Unit/UI tests:** Confirmation button enabled/disabled states; submit error; double click; successful navigation; confirmation summary displays current revision.

**UI/UX:** Button text states the consequence; final review is readable and editable before submission; confirmation is not hidden in a menu.

### E5-S3 — Show generation progress and quality results

**Story:** As a user, I can track the run stages and see test outcomes.

**Prerequisites:** E2A-S3, E4-S5. **Features:** Run detail page; stage status; refresh/poll; failure and quality report display. **Steps:** Connect run API → render stage timeline → refresh while active → render final report/error detail.

**Acceptance criteria:** UI updates current stage; terminal status is clear; quality report distinguishes pass/fail/not-run; failure identifies stage and useful detail.

**Unit/UI tests:** Status-to-view mapping; polling lifecycle; terminal-state stop; failed/not-run quality display; loading and API error states.

**UI/UX:** Simple ordered progress timeline; do not imply parallel execution; keep technical logs expandable.

### E5-S4 — Provide generated project handoff

**Story:** As a user, I can retrieve and run the generated project when the factory finishes.

**Prerequisites:** E3B-S1, E4-S5. **Features:** Package or expose run workspace; project download; run instructions. **Steps:** Define artifact packaging → expose authorized download endpoint → provide README/run commands → show handoff when available.

**Acceptance criteria:** Completed run exposes generated project files; failed runs can expose available artifacts with clear status; download belongs to the correct run; instructions list prerequisites and commands.

**Unit/integration tests:** Packaging contents; path traversal protection; completed/failed run download behavior; generated archive readability.

**UI/UX:** Clear download action and generated README; explain whether quality checks passed before handoff.

### E5-S5 — Verify the multi-revision browser journey

**Story:** As a user, I can revise confirmed requirements more than once and see each revision produce its own run and project handoff.

**Prerequisites:** E5-S1 through E5-S4; a running API, Temporal development server, and configured LLM provider. **Features:** Real Chromium interaction; requirement chat; explicit confirmation; revision creation; run status and quality polling; per-run ZIP verification. **Steps:** Start from a water-tracking prompt → confirm and start a run → create a revision that changes the product to garage management → confirm and start a second run → create another revision that adds vehicle fields → confirm and start a third run → verify all runs and archives.

**Acceptance criteria:** Playwright drives the real React UI and Spring API without intercepting application or model requests; each revision has a distinct requirement session and run ID; open questions must be resolved through the conversation before confirmation; all three runs complete with passing quality reports; every run has an independent readable ZIP containing the README, backend Maven project, and frontend package; the final project can be downloaded from the UI. A failure reports the run ID, failed stage, and stage summary.

**Unit/integration tests:** `npm --prefix frontend run test:e2e` against a running factory configured with an isolated database and workspace; Chromium trace, screenshot, and video are retained on failure.

**UI/UX:** Follow the same visible chat, review, confirmation, progress, and handoff controls available to a real user. Keep revisions sequential and show the final run's current state.
