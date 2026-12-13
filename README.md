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
