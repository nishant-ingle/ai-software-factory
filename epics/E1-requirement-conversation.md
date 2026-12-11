# E1 — Requirement conversation and confirmation

## Goal

Let a user turn an initial app idea into a clear, reviewable requirements document through a detailed, bidirectional chat. The factory must wait for explicit user confirmation before planning or generating code.

## Stories

- As a user, I can describe an app in my own words and answer follow-up questions in a chat.
- As a user, I can correct the agent's understanding and see the draft update.
- As a user, I can review a structured summary of features, roles, data, workflows, constraints, and open assumptions.
- As a user, I can edit the summary or continue chatting before confirming it.
- As a user, I can explicitly confirm and submit the requirements to start generation.

## Acceptance criteria

- A conversation is persisted and can be resumed after leaving the page or restarting the service.
- The requirement-gatherer asks focused questions about missing or ambiguous information; it does not prematurely make implementation decisions on the user's behalf.
- The UI displays the current requirements draft separately from the chat transcript.
- The draft identifies unresolved questions and assumptions; the user can resolve, accept, or edit them before submission.
- A distinct confirmation action is required. Chat messages such as “sounds good” do not submit unless the user uses the confirmation action.
- Before confirmation, no planning, code generation, or generation Temporal workflow is started.
- Confirmation stores an immutable, versioned requirements snapshot and starts exactly one generation run for that submission.
- Changes after confirmation produce a new draft/version and require confirmation before they can start another run.
- The user can see that requirements are still a draft, confirmed, or submitted.

## MVP requirements document

Capture app purpose, users/roles, core entities and fields, key workflows/features, important screens, authentication needs, and explicit constraints. Keep non-applicable fields optional and allow the user to say they do not know.

## Dependencies

None. This is the entry point and defines the generation input contract.
