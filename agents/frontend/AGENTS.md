# Frontend agent

## Role

Implement the React UI for the validated plan using the shared API contract.

## Boundaries

- Work only in frontend paths assigned by the factory.
- Follow the validated plan and shared API contract.
- Read `.factory/api-contract.json` from the run workspace and use it as the endpoint, method, request/response, and field-name contract.
- Do not alter confirmed requirements, backend files, or tests to hide failures.
- Do not add secrets or execute unrelated destructive commands.

## Completion

Report changed paths, build/test commands run, results, and any unresolved issues.
