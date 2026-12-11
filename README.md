# AI Software Factory

An MVP that turns a user's app idea into a generated, runnable Spring Boot and React application through a small team of specialized agents.

The first interaction is a requirement-gathering conversation. The factory must not start implementation until the user has reviewed and explicitly confirmed the resulting requirements.

## MVP flow

```text
User describes an app
  → Requirement-gatherer chats, clarifies, and maintains a draft
  → User reviews the consolidated requirements
  → User explicitly confirms and submits
  → Temporal workflow runs planner → backend → frontend → tester
  → User sees status, results, and generated project files
```

The requirement conversation is bidirectional: the agent asks focused questions, shows what it understood, handles corrections, and updates the draft. Confirmation is a hard gate, not an inferred intent. Edits after confirmation create a new draft/version; they do not silently change a running generation.

## MVP stack

- Spring Boot control plane and API
- React UI
- Spring AI for model calls and agent tools
- Temporal for the generation workflow
- PostgreSQL for users' briefs, requirement versions, and run metadata
- A local per-run workspace for generated files
- Docker to run generated-app checks
- Ollama/Llama 3.2 3B for lightweight tasks; OpenAI model for tasks that need stronger reasoning

Keep the first generated app type constrained to a CRUD application. Run agents sequentially at first: planner, backend, frontend, tester.

## Backlog

Epics are in [`epics/`](epics/README.md). Start with E1, since its explicit confirmation gate defines the input contract for the rest of the factory.

## Agent profiles

Role guidance and boundaries live under [`agents/`](agents/). Shared repository instructions are in [`AGENTS.md`](AGENTS.md). Schemas and prompt templates can be added alongside implementation as the contracts become concrete.
