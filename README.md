# AI Software Factory

AI Software Factory turns an app idea into a generated Spring Boot and React CRUD application. A requirement-gatherer first helps you clarify the idea. Generation starts only after you review and confirm the requirements.

## What happens

```text
Idea → requirements conversation → review and confirmation → plan and tests
     → backend and frontend generation → quality checks → project download
```

The Temporal workflow runs planning, test authoring, workspace setup, backend generation, frontend generation, and quality checks in order. When checks fail, the factory can make a limited number of targeted repairs and rerun checks. A run is marked complete only when its required automated checks pass. Automated checks cannot guarantee that an app has no bugs; review and try the generated app yourself.

![Agent workflow](./docs/agent-workflow.svg)

## Requirements

- Java 21
- Apache Maven 3.9 or newer
- Node.js 20 or newer with npm
- [Temporal CLI](https://docs.temporal.io/cli/setup-cli) for the local development service
- A model provider: Ollama with `llama3.2:3b` (the default), or an OpenAI API key

On macOS with Homebrew, install Temporal CLI with `brew install temporal`. See the [official installation guide](https://docs.temporal.io/cli/setup-cli) for other platforms. The factory's Temporal workflow tests use an in-process test service, but running the app locally requires a Temporal service.

For Ollama, make sure Ollama is running and the configured model is available. For OpenAI, add your key to the ignored local environment file described below; do not put credentials in the tracked `.env.example`.

## Start the factory

Run these commands in three separate terminals. They locate the repository root automatically, so they also work if your terminal is already inside `backend/` or `frontend/`. Keep all three processes running while you use the factory.

### Terminal 1: Temporal

```bash
REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT"
temporal server start-dev --db-filename temporal.db
```

The Temporal development service listens on `localhost:7233`; its Web UI is at `http://localhost:8233`. The database file keeps local Temporal state between restarts. To use the default in-memory development database instead, omit `--db-filename temporal.db`.

### Terminal 2: API

Create an ignored local environment file once:

```bash
cp .env.example .env.local
```

Edit `.env.local` if you need to change the model provider. For OpenAI, set `LLM_PROVIDER=openai`, `LLM_MODEL=o4-mini`, and `OPENAI_API_KEY=...`. The planner uses the same provider by default; override it with `FACTORY_PLANNER_PROVIDER` and `FACTORY_PLANNER_MODEL` if needed.

Then start the API:

```bash
REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT/backend"
set -a
source "$REPO_ROOT/.env.local"
set +a
mvn spring-boot:run
```

The API listens on `http://localhost:8080` by default. It starts the Temporal worker and accepts up to two generation activities at once. Set `FACTORY_MAX_CONCURRENT_ACTIVITIES` in `.env.local` to change that limit.

### Terminal 3: UI

```bash
REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT/frontend"
npm ci
npm run dev
```

Open the Vite URL printed in the terminal, usually `http://localhost:5173`.

To stop the factory, press `Ctrl+C` in each terminal. Keep Temporal running while API workflows are active.

## Use the factory

1. Enter an app idea in **Your app idea**. For example:

   > Build a water-intake tracker. Let me record each glass, set a daily goal and glass size, save my wake-up time and reminder preferences, and see today's progress and past days. For this version, store reminder and sound preferences as data; do not schedule notifications or play audio.

2. Answer the requirement-gatherer's questions. Correct its understanding and review the structured draft. Save edits before continuing the conversation. Assumptions and open questions appear separately.

3. Review the final requirements summary. Resolve open questions and select **Confirm requirements and start generation**. Chat messages alone do not start a run.

4. Follow the run page as the factory plans the app, writes tests, generates the backend and frontend, and runs quality checks. Repairs are bounded by `FACTORY_MAX_REPAIRS` (default `2`). If a run fails, review its report; a partial project may still be downloadable.

5. When files are ready, download the run-specific ZIP or inspect the local workspace. The generated app is stored under `output-projects/<run-id>/` at the repository root by default. Set `FACTORY_WORKSPACE_ROOT` to change the workspace root.

The current template supports CRUD apps. It does not implement real scheduled reminders, background timers, audio playback, file uploads, or other unsupported capabilities. Planning reports unsupported or blocking requests rather than silently pretending they work.

## Run a generated app

Unzip the handoff or change into the run directory. Open two terminals in that generated project directory:

```bash
# Terminal 1: start the backend
mvn -f backend/pom.xml spring-boot:run
```

```bash
# Terminal 2: start the frontend
cd frontend
npm ci
npm run dev
```

Open the Vite URL printed by the frontend. The frontend proxies `/api` requests to the backend. Stop the generated app with `Ctrl+C` in both terminals. Each generated project includes its own `README.md` with these commands.

## Start another idea

The UI has **Create a revision** for making a new draft from confirmed requirements. It does not yet have a session history or a **New idea** button. To start an unrelated idea in the same browser, open the browser developer console on the factory UI and run:

```js
localStorage.removeItem('factory-session');
localStorage.removeItem('factory-run');
location.reload();
```

This clears the browser's active-session pointers; it does not delete saved requirements, runs, or generated files.

## Data locations and configuration

- Requirements and run records: `backend/data/` by default (`FACTORY_DB_URL` changes the database URL).
- Generated projects: `output-projects/<run-id>/` at the repository root by default (`FACTORY_WORKSPACE_ROOT` changes the root).
- Temporal local state: `temporal.db` in the repository root with the command above.
- Agent profiles: [`agents/`](./agents/); shared instructions: [`AGENTS.md`](./AGENTS.md).
- Epics and acceptance criteria: [`docs/epics/`](./docs/epics/README.md).

The `.env.local` file is ignored by Git. Useful settings include `FACTORY_PORT`, `FACTORY_DB_URL`, `FACTORY_WORKSPACE_ROOT`, `TEMPORAL_TARGET`, `TEMPORAL_NAMESPACE`, `FACTORY_MAX_CONCURRENT_ACTIVITIES`, `FACTORY_ACTIVITY_MAX_ATTEMPTS`, and `FACTORY_MAX_REPAIRS`.

If the run reports `Planner provider could not be reached`, check the API's model settings. `.env.example` selects Ollama at `http://localhost:11434`; Ollama must be running with the configured model available. If you use OpenAI, set `LLM_PROVIDER=openai` and `OPENAI_API_KEY` in `.env.local`, then restart the API. A shell message such as `cd: backend: No such file or directory` usually means the terminal was already in `backend/`; the commands above resolve that location automatically.

## Development checks

Run the backend suite (end-to-end tests start local generated app processes):

```bash
mvn -f backend/pom.xml test
```

Run the factory UI tests and build:

```bash
npm --prefix frontend test
npm --prefix frontend run build
```

The CRUD template has its own frontend and backend checks under `templates/crud-app/`.

## Browser end-to-end acceptance

The Playwright journey in `frontend/e2e/factory-journey.spec.js` uses Chromium to operate the actual UI and API. It creates a water tracker, revises it into a garage vehicle manager, adds fields in a second revision, and verifies that all three confirmed runs complete with passing quality reports and separate downloadable projects. It uses the configured live LLM provider and performs three full generation runs, so it takes longer and consumes model/build resources than the unit suites.

Start Temporal and the API as described above. For safe repeatable runs, use a temporary `FACTORY_DB_URL` and `FACTORY_WORKSPACE_ROOT`, and a disposable Temporal dev database. Then install the browser and run:

```bash
npm --prefix frontend ci
npx --prefix frontend exec playwright install chromium
npm --prefix frontend run test:e2e
```

Playwright starts the Vite UI automatically. The API must be reachable at `http://127.0.0.1:8080`; set `FACTORY_E2E_API_URL` or `FACTORY_E2E_UI_URL` if you use different addresses. On a failure, Playwright saves a trace, screenshot, and video under `frontend/test-results/`.
