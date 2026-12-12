# AI Software Factory

An MVP that turns a user's app idea into a generated, runnable Spring Boot and React application through a small team of specialized agents.

The first interaction is a requirement-gathering conversation. The factory must not start implementation until the user has reviewed and explicitly confirmed the resulting requirements.

## MVP flow

```text
User describes an app
  → Requirement-gatherer chats, clarifies, and maintains a draft
  → User reviews the consolidated requirements
  → User explicitly confirms and submits
  → E2A orchestration runs E2B planning → E3A test authoring → E3 backend/frontend implementation → E4 checks
  → User sees status, results, and generated project files
```
![agent-workflow](./docs/agent-workflow.svg)

The requirement conversation is bidirectional: the agent asks focused questions, shows what it understood, handles corrections, and updates the draft. Confirmation is a hard gate, not an inferred intent. Edits after confirmation create a new draft/version; they do not silently change a running generation.

## MVP stack

- Spring Boot control plane and API
- React UI
- Spring AI for model calls and agent tools
- Temporal for the generation workflow
- Default capacity of two concurrent generation activities across runs; additional runs wait in Temporal's task queue
- PostgreSQL for users' briefs, requirement versions, and run metadata
- A local per-run workspace for generated files
- Docker to run generated-app checks
- Ollama/Llama 3.2 3B for lightweight tasks; OpenAI model for tasks that need stronger reasoning

Keep the first generated app type constrained to a CRUD application. E2A orchestrates each run; within it, execute E2B planning → E3A test authoring → backend-dev → frontend-dev → E4 quality checks sequentially. Tests are written from the plan and shared API contract before implementation; E4 runs them after implementation and drives the bounded repair loop. Across runs, allow at most two generation activities to execute concurrently by default; additional submitted runs wait in the queue.

## Backlog

Epics and implementation-ready stories are in [`docs/epics/`](docs/epics/README.md). Start with E1, since its explicit confirmation gate defines the input contract for the rest of the factory. Repository instructions point agents to this backlog; agents should read the relevant epic story file before implementing work.

## Agent profiles

Role guidance and boundaries live under [`agents/`](agents/). Shared repository instructions are in [`AGENTS.md`](AGENTS.md). Schemas and prompt templates can be added alongside implementation as the contracts become concrete.

## Run the E1 requirements flow locally

Start Ollama with the configured model or select the OpenAI environment, then launch the API and UI in separate terminals:

```bash
cd backend
set -a && source ../.env.example && set +a
mvn spring-boot:run
```

```bash
cd frontend
npm install
npm run dev
```

Use a private local env file with `LLM_PROVIDER=openai`, `LLM_MODEL=o4-mini`, and your API key to route the requirement-gatherer through OpenAI. The API reads configuration from environment variables and does not commit credentials. Requirements data persists in the local H2 file database at `backend/data/` by default. After confirmation, E1 stores an immutable requirements snapshot and a unique submission record; E2A will consume that submission to start generation.
