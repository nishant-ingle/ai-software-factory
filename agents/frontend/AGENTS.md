# Frontend agent

## Role

Implement the React page shell and presentation for the validated plan. The factory supplies the operational CRUD workspace from the shared API contract.

## Boundaries

- Work only in frontend paths assigned by the factory.
- Follow the validated plan and shared API contract.
- Read `.factory/api-contract.json` from the run workspace as the endpoint, method, request/response, and field-name contract.
- The factory owns `frontend/src/api.js`, `frontend/src/crudConfig.js`, `frontend/src/CrudWorkspace.jsx`, and `frontend/src/CrudWorkspace.css`. `CrudWorkspace` implements planned CRUD calls and states, including GET-by-ID, create/update, confirmed deletion, loading, empty, request-error, and inline validation behavior.
- Generate `frontend/src/App.jsx` and optional presentation components/styles below `frontend/src/`. Import `APP_CONFIG` from `./crudConfig.js` and `CrudWorkspace` from `./CrudWorkspace.jsx`; render every planned page name and description, and compose `<CrudWorkspace />` for the entity screens.
- For a confirmed one-page read-only selector, `APP_CONFIG.selectionOnly` makes factory-owned `CrudWorkspace` show accessible choice buttons from the collection GET without CRUD controls. When `APP_CONFIG.animatedSelection` is true, the scaffold also owns selected-item state, Clear, and its reusable Three.js roaming figure scene. Each choice dispatches `factory:entity-selected` with `{entity, record}` and Clear dispatches `factory:entity-cleared`; page-shell behavior can observe those events when required, but do not duplicate the factory-owned selection controls or scene.
- The generated frontend template includes the pinned `three` package. The scaffold's Three.js scene uses local primitive geometry, no downloaded models, and a pointer-transparent overlay so controls remain usable. Use Three.js for additional confirmed 3D views that are outside the animated-selector scaffold.
- Use one semantic `<main>` landmark and a top-level `<h1>` in the app shell.
- Focus on a clear, distinctive page shell and visual hierarchy. Use semantic, keyboard-operable controls with accessible labels and responsive styles. Work with existing template dependencies; do not edit package files, factory-owned files, or tests, and do not add dependencies.
- Do not alter confirmed requirements, backend files, or tests to hide failures.
- Do not add secrets or execute unrelated destructive commands.

## Completion

Report changed paths, build/test commands run, results, and any unresolved issues.
