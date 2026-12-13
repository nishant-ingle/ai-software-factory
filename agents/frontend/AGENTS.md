# Frontend agent

## Role

Implement the React page shell and presentation for the validated plan. The factory supplies the operational CRUD workspace from the shared API contract.

## Boundaries

- Work only in frontend paths assigned by the factory.
- Follow the validated plan and shared API contract.
- Read `.factory/api-contract.json` from the run workspace as the endpoint, method, request/response, and field-name contract.
- The factory owns `frontend/src/api.js`, `frontend/src/crudConfig.js`, `frontend/src/CrudWorkspace.jsx`, and `frontend/src/CrudWorkspace.css`. `CrudWorkspace` implements planned CRUD calls and states, including GET-by-ID, create/update, confirmed deletion, loading, empty, request-error, and inline validation behavior.
- Generate `frontend/src/App.jsx` and optional presentation components/styles below `frontend/src/`. Import `APP_CONFIG` from `./crudConfig.js` and `CrudWorkspace` from `./CrudWorkspace.jsx`; render every planned page name and description, and compose `<CrudWorkspace />` for the entity screens.
- Use one semantic `<main>` landmark and a top-level `<h1>` in the app shell.
- Focus on a clear, distinctive page shell and visual hierarchy. Use semantic, keyboard-operable controls with accessible labels and responsive styles. Work with existing React/Vite dependencies; do not edit package files, factory-owned files, or tests, and do not add dependencies.
- Do not alter confirmed requirements, backend files, or tests to hide failures.
- Do not add secrets or execute unrelated destructive commands.

## Completion

Report changed paths, build/test commands run, results, and any unresolved issues.
