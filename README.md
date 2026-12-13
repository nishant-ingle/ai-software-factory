# AI Software Factory

An MVP that turns a user's app idea into a generated, runnable Spring Boot and React application through a small team of specialized agents.

The first interaction is a requirement-gathering conversation. The factory must not start implementation until the user has reviewed and explicitly confirmed the resulting requirements.

## MVP flow

```text
User describes an app
  → Requirement-gatherer chats, clarifies, and maintains a draft
  → User reviews the consolidated requirements
  → User explicitly confirms and submits
  → E2A orchestration runs E2B planning → E3A test authoring → E3B workspace setup → backend-dev (shared API contract) → frontend-dev → E4 checks
  → User sees status, results, and generated project files
```
![agent-workflow](./docs/agent-workflow.svg)

The requirement conversation is bidirectional: the agent asks focused questions, shows what it understood, handles corrections, and updates the draft. Confirmation is a hard gate, not an inferred intent. Edits after confirmation create a new draft/version; they do not silently change a running generation.

## MVP stack

- Spring Boot control plane and API
- React UI
- Direct model-provider integrations through the backend's configured HTTP clients
- Temporal for the generation workflow
- Default capacity of two concurrent generation activities across runs; additional runs wait in Temporal's task queue
- H2 for users' briefs, requirement versions, and run metadata (local file by default)
- A local per-run workspace for generated files
- Local Maven, npm, and process-based checks for generated apps
- Ollama/Llama 3.2 3B for lightweight tasks; OpenAI model for tasks that need stronger reasoning

Keep the first generated app type constrained to a CRUD application. E2A orchestrates each run; within it, execute E2B planning → E3A test authoring → E3B workspace setup → E3B backend-dev → E3B frontend-dev → E4 quality checks sequentially. E2B writes `.factory/api-contract.json` from the validated plan; E3A, backend-dev, and frontend-dev use the same contract while preserving the tests authored by E3A. E4 runs the checks after implementation and drives the bounded repair loop. Across runs, allow at most two generation activities to execute concurrently by default; additional submitted runs wait in the queue.

## Backlog

Epics and implementation-ready stories are in [`docs/epics/`](docs/epics/README.md). Start with E1, since its explicit confirmation gate defines the input contract for the rest of the factory. Repository instructions point agents to this backlog; agents should read the relevant epic story file before implementing work.

## Agent profiles

Role guidance and boundaries live under [`agents/`](agents/). Shared repository instructions are in [`AGENTS.md`](AGENTS.md). Schemas and prompt templates can be added alongside implementation as the contracts become concrete.

## Run the requirements and orchestration flow locally

Start a local Temporal development service in one terminal:

```bash
temporal server start-dev
```

Then start the API and UI in separate terminals. The API starts one Temporal worker on `software-factory`; it accepts at most two generation activities concurrently by default. Override this with `FACTORY_MAX_CONCURRENT_ACTIVITIES`.

```bash
cd backend
set -a && source ../.env.example && set +a
mvn spring-boot:run
```

```bash
cd frontend
npm ci
npm run dev
```

Use a private local env file with `LLM_PROVIDER=openai`, `LLM_MODEL=o4-mini`, and your API key to route the requirement-gatherer through OpenAI. The planner uses those settings by default; set `FACTORY_PLANNER_PROVIDER` and `FACTORY_PLANNER_MODEL` to configure it separately. The API reads configuration from environment variables and does not commit credentials. Requirements and run state persist in the local H2 file database at `backend/data/` by default. Explicit confirmation creates an immutable snapshot and an after-commit listener starts its run; the UI also submits it to `POST /api/runs`, which safely returns the same run. Stage handlers resolve each run to its own directory below `output-projects/`; override the root with `FACTORY_WORKSPACE_ROOT`. Query a run with `GET /api/runs/{runId}`.

E2A provides the durable workflow, activity retries, status persistence, and worker capacity. E2B planning is registered and writes validated `.factory/plan.json` and `.factory/api-contract.json` artifacts in the run workspace from the confirmed snapshot, shared `AGENTS.md`, and `agents/planner/AGENTS.md`. E3A test authoring writes test files plus `.factory/test-manifest.json` before implementation. E3B prepares the CRUD template, preserves authored tests, and generates the Spring Boot backend and React frontend against the shared contract. E4 runs backend, frontend, and CRUD integration checks, routes eligible failures through bounded repairs, and produces a quality report. E5 exposes run progress, quality results, and a run-scoped project ZIP with setup instructions. Set `FACTORY_AGENTS_ROOT`, `FACTORY_SHARED_INSTRUCTIONS`, or `FACTORY_TEMPLATE_ROOT` if the app is launched from a directory where the defaults do not resolve.

## A user's end-to-end walkthrough

### 1. Start the factory

Start Temporal, the Spring Boot API, and the React UI using the commands above. Keep the Temporal and API terminals running while the factory is generating an app. Open the Vite URL printed in the UI terminal, usually `http://localhost:5173`.

### 2. Describe an idea

In **Your app idea**, enter a prompt in your own words. For example:

> Build a water-intake tracking app. Let me record each glass of water and set a daily goal and glass size. Save my wake-up time and reminder preferences, including timer interval, sound name, and volume. Show today's progress and a history of past days. For this version, store reminder and sound preferences as data; do not schedule real notifications or play audio.

This is a starting point, not a complete specification. The requirement-gatherer asks about details that affect what gets built. For this example, it may clarify the glass size and daily goal, reminder interval and quiet hours, the progress/history screens, and whether data is for one person on one device. The exact questions depend on the prompt and model response. This MVP generates CRUD apps; actual scheduled reminders, background timers, audio playback, and file uploads are outside its supported template. If you need those behaviors, say so during requirements review and expect planning to identify them as unsupported or blocking instead of silently treating saved settings as working reminders or music.

Reply in the conversation, correct misunderstandings, and use the requirements panel to review or edit the structured draft. Assumptions and open questions are shown separately. Save edits before confirming. The factory does not start generation just because you described the idea or sent a chat reply.

### 3. Review and confirm

Read the final requirements summary, including users, features, screens, entities and fields, constraints, assumptions, and open questions. Resolve open questions and save your last edits. When the draft reflects what you want built, select **Confirm requirements and start generation**. This confirmation records an immutable requirements snapshot and submits one run for that version.

### 4. Follow generation and quality checks

The run page shows the current stage in order: planning, test authoring, workspace setup, backend, frontend, and quality checks. The factory writes tests before implementation, then checks the generated Spring Boot and React app together. If a check fails, the workflow may route the issue to the responsible developer agent and rerun checks, up to the configured repair limit (`FACTORY_MAX_REPAIRS`, default `2`).

The factory only marks a run complete when all required automated quality checks pass. It cannot promise that an app has no bugs: automated checks cover the behaviors and criteria they exercise, and you should still try the app yourself. If generation fails or the repair limit is reached, the dashboard shows the failure and report; a partial project may still be available to download.

### 5. Find and run the generated app

With the documented startup command (`cd backend` before `mvn spring-boot:run`), each run's files are stored locally at:

```text
backend/output-projects/<run-id>/
```

If `FACTORY_WORKSPACE_ROOT` is set, that configured root is used instead. When files are ready, the run page also offers a ZIP download. The archive includes a generated `README.md` with prerequisites and commands. To run the app from its project directory, use two terminals:

```bash
# Terminal 1: from the generated project directory
mvn -f backend/pom.xml spring-boot:run
```

```bash
# Terminal 2: from the generated project directory
cd frontend
npm ci
npm run dev
```

Open the Vite URL printed by the frontend. The frontend proxies `/api` requests to the backend. To stop the generated app, press `Ctrl+C` in both generated-app terminals. The factory's Temporal service, API, and UI are separate processes; leave them running if you want to submit another idea.

### 6. Start another independent idea

The current UI supports **Create a revision**, which starts a new draft based on the confirmed requirements. It does not yet include a session history or a **New idea** button for an unrelated prompt. To begin a separate idea in the same browser, open the browser developer console on the factory UI origin and run:

```js
localStorage.removeItem('factory-session');
localStorage.removeItem('factory-run');
location.reload();
```

The welcome screen will appear, and you can enter another prompt. This clears only the browser's pointers to the active session and run; it does not delete prior requirements, runs, or generated files from the local database and workspace directory.
