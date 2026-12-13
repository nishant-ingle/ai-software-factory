# E5-S1 journey — Requirements conversation and draft review

## The user's path

A person lands on the Software Factory welcome screen and sees one clear starting point: describe the application they want to build. The idea field is labeled for assistive technology, gives a live character count, and keeps the prompt in place if starting a conversation fails. A pending label appears while the request is in flight, so the person knows the factory is working.

After the requirement-gatherer responds, the screen becomes a two-part workspace. The left side is the conversation: each turn is shown with its speaker, and the transcript is announced as a polite live log. The reply field has a real accessible label and submits with Enter. The right side is a separate, editable requirements draft. It shows the app name and purpose, users, entities and fields, features, screens, authentication, and constraints. A divider groups assumptions and unresolved questions so these are easy to distinguish from agreed requirements. The session's Draft or Confirmed status stays visible above the chat.

The user can edit a draft field and save it. The client sends the current session version with the structured draft, converts line-based list fields to arrays, and replaces the displayed draft with the server's returned revision. If saving fails, the error is announced and the user's unsaved edits remain in the controls. The same preservation behavior applies when sending a reply or starting from the initial prompt: failed requests do not clear what the user typed.

When the page opens with a saved session ID, it first announces that it is resuming. It then loads the session and its transcript, restoring the editable draft in the adjacent panel. If there are no turns yet, a calm empty-state message explains how to continue. If resume fails, the person gets a clear error while the page returns to the available start flow.

The two-column layout collapses to one column on narrow screens. Headings, labeled controls, a semantic transcript log, visible focus rings, and status/error announcements support keyboard and assistive-technology use. Once the requirements are ready, the existing explicit confirmation action remains available from the review panel; E5-S1 itself does not start generation from a chat turn.

## Implementation map

- React screen and API integration: `frontend/src/App.jsx`
- Responsive and interaction styles: `frontend/src/requirements.css`
- Component coverage: `frontend/src/App.test.jsx`
- Vitest setup and configuration: `frontend/src/test/setup.js`, `frontend/vite.config.js`
- Relevant API routes: `/api/requirements`, `/api/requirements/{sessionId}`, `/api/requirements/{sessionId}/messages`, and `/api/requirements/{sessionId}/draft`

## Verification evidence

- `npm --prefix frontend run test` — 6 UI tests passed, covering conversation start/rendering, keyboard reply and error preservation, draft editing and saved revision rendering, resume loading and empty state, resumed transcript/draft, and initial prompt preservation after an error.
- `npm --prefix frontend run build` — Vite production build completed successfully.
