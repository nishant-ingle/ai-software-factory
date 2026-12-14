# AI Software Factory

AI Software Factory turns an app idea into a generated Spring Boot and React CRUD application. A requirement-gatherer first helps you clarify the idea. Generation starts only after you review and confirm the requirements.

## What happens

```text
Idea → requirements conversation → review and confirmation → pre-flight check
     → plan and tests
     → backend and frontend generation → quality checks → project download
```

The E8 pre-flight check assesses the complete confirmed request before test authoring or project setup. It checks known capability limits, validates a candidate plan against the confirmed requirements, verifies requirement-to-plan evidence, and checks the local build tools and templates. If anything is unsupported or unverified, the run stops before creating a generated project and shows the blocker. A ready result continues into planning and generation with that same validated plan.

The Temporal workflow runs planning, test authoring, workspace setup, backend generation, frontend generation, and quality checks in order. When checks fail, the factory can make a limited number of targeted repairs and rerun checks. A run is marked complete only when its required automated checks pass. Automated checks cannot guarantee that an app has no bugs; review and try the generated app yourself.

Quality checks include Playwright journeys authored from the generated app's confirmed features. The factory starts the generated backend and frontend on isolated ports, runs happy, relevant negative, and multi-step browser scenarios against that app, and saves reports and failure media under `.factory/app-e2e-results/`. Application failures feed into the existing bounded backend/frontend repair loop; setup failures are reported separately.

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

4. The pre-flight check reviews the full request. If it finds an unsupported capability, missing prerequisite, or requirement without a verified plan mapping, it explains the blocker and stops before creating a project. If it passes, the same validated plan continues into the generation workflow.

5. Follow the run page as the factory plans the app, writes tests, generates the backend and frontend, and runs quality checks. Repairs are bounded by `FACTORY_MAX_REPAIRS` (default `2`). If a run fails, review its report; a partial project may still be downloadable.

6. When files are ready, download the run-specific ZIP or inspect the local workspace. The generated app is stored under `output-projects/<run-id>/` at the repository root by default. Set `FACTORY_WORKSPACE_ROOT` to change the workspace root.

The current generator supports CRUD apps, local search over loaded collection records, read-only collection selectors, and a narrow single-page selector with locally modeled Three.js figures. The pre-flight catalog blocks capabilities the current generator cannot deliver, including authentication, payment processing, third-party services, video, audio playback, real-time messaging, file storage, notifications, scheduled/background jobs, multi-tenancy, native mobile apps, and remote deployment. Its complexity matrix includes supported requests that proceed through real builds and browser checks, plus unsupported requests that must stop before project setup. A ready result confirms a verified delivery path; it does not guarantee a generated app is free of defects.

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

The Playwright suite uses Chromium to operate the actual UI and API. `frontend/e2e/factory-journey.spec.js` checks draft recovery, multi-revision handoff, and twelve additional app prompts across CRUD domains. `frontend/e2e/manupedia.spec.js` creates a local cat-breed search app, then starts the generated Spring Boot and React apps and checks the search results in the browser. The [E9 generated-app E2E journey](docs/epics/E9-generated-app-e2e/journey.md) describes the generated-project checks, repair flow, and passing evidence. The ManuPedia scenario uses the configured live LLM provider and one full generation run, so it takes longer and consumes model/build resources than the unit suites.

Start Temporal and the API as described above. For safe repeatable runs, use a temporary `FACTORY_DB_URL` and `FACTORY_WORKSPACE_ROOT`, and a disposable Temporal dev database. Then install the browser and run:

```bash
npm --prefix frontend ci
npx --prefix frontend exec playwright install chromium
npm --prefix frontend run test:e2e
```

Playwright starts an isolated Vite UI on port 5174. The API must be reachable at `http://127.0.0.1:8080`; set `FACTORY_E2E_API_URL` for another API address. Vite proxies browser calls through `/api` using that same API address; set `VITE_API_PROXY_TARGET` to override the proxy target. Set `FACTORY_E2E_UI_URL` only when reusing an already-running alternate UI. On a failure, Playwright saves a trace, screenshot, and video under `frontend/test-results/`.

To run only the generated-app journey, use `npm --prefix frontend run test:e2e -- --grep ManuPedia`. It leaves the generated project under `output-projects/<run-id>` and verifies the app itself after the factory quality stage. Playwright records video for successful runs as well as failures.
