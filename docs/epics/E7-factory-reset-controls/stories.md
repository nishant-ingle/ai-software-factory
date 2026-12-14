# E7 — Factory reset controls

## Epic outcome

Let a user clear the AI Software Factory's saved session and run pointer from the current browser without running a console snippet.

## Epic completion acceptance criterion

After E7-S1 is implemented and its acceptance criteria pass, create `journey.md` in this directory following the [shared journey specification](../README.md#journeymd-specification). Describe the triple-click guard, the browser state removed, and the server-side data that remains untouched. Include only verification evidence that was actually collected.

### E7-S1 — Add a guarded Reset All button

**Story:** As a user, I can reset the factory UI from its header instead of using a JavaScript console snippet.

**Prerequisites:** E5-S1. **Features:** Header button; three-click guard; two-second click window; danger tooltip; accessible progress and reset feedback. **Steps:** Add a header action → count three consecutive clicks within the guard window → clear the factory's saved browser keys and in-memory UI state → return to the start screen.

**Reset scope:** Clear only `factory-session` and `factory-run` from this origin's `localStorage`, along with the corresponding React state. Preserve unrelated browser storage. Resetting the UI does not delete database records, cancel Temporal workflows, or remove generated project directories.

**Acceptance criteria:** The button is visible in the header across loading, start, and conversation screens; it is disabled while the session is loading or a request is in progress; the first two clicks do not reset anything; three clicks within two seconds perform the reset; if the window expires, the count returns to zero and the user receives feedback; the reset clears the saved factory session/run pointers, unsent prompt, conversation view, and run view; unrelated `localStorage` entries remain; the start screen appears with a clear success message; the tooltip is available on hover and keyboard focus and clearly warns that the reset clears this browser's saved factory state but does not stop active runs or delete generated projects.

**Unit/UI tests:** Verify initial button availability and tooltip; verify clicks one and two leave factory state intact; verify the third click clears only factory keys and resets the view; verify the click count expires and restarts; verify the control is disabled during loading and requests.

**UI/UX:** Label the action “Reset all.” Style it as a danger action. The tooltip states both the consequence and the reset boundary. Show the current count after the first and second clicks, and announce reset progress/completion using a status message. Keep the control usable on narrow screens and keyboard accessible.
