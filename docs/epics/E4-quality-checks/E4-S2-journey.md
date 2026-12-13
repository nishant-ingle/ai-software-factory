# E4-S2 — Backend and frontend integration journey

## Outcome

The quality stage verifies that the generated frontend API client and backend agree on the shared OpenAPI contract, then runs a representative CRUD scenario against the running backend while the frontend dev server is live.

## Walkthrough

After the independent backend and frontend test checks, IntegrationCheckRunner opens the run workspace and reads .factory/api-contract.json. It compares the operation list embedded in frontend/src/api.js against every method and path in the OpenAPI paths. A missing, malformed, or mismatched contract fails integration before any services start.

For a valid contract, the runner locates a collection route supporting list/create and its item route supporting read/update/delete. It starts the generated Spring Boot app with a unique in-memory H2 database and a dynamically selected local port. It waits for the health endpoint, starts Vite on a separate local port, and waits for Vite's ready signal. The browser API client module is then loaded by Node with the backend base URL supplied for this run.

The client creates a sample entity using the request schema in the OpenAPI contract, lists the collection, reads the new item, updates it, deletes it, and confirms that a subsequent read returns 404. Any failed HTTP response or client-side contract rejection fails the integration check. Both processes are forcibly stopped in a finally block. Bounded service output and smoke results are retained under .factory/ as evidence.

## Story implementation

- IntegrationCheckRunner.java verifies contract parity, starts local services, uses isolated test data, runs client-driven CRUD, records results, and cleans up.
- QualityStageHandler.java adds integration as a separately classified check in the quality stage report.
- IntegrationCheckRunnerTest.java launches a generated fixture and verifies contract parity, the full CRUD journey, and service cleanup.

## Verification trail

- mvn -q -f backend/pom.xml -Dtest=IntegrationCheckRunnerTest,CommandCheckRunnerTest,RunServiceTest test — passed. The integration fixture starts Spring Boot and Vite, exercises CRUD through the generated API client, and confirms both service ports close afterward.
- npm --prefix frontend run build — passed.
- git diff --check — passed.

The frontend server readiness check uses Vite's ready output because local HTTP requests to the Vite port time out in this test runtime even though Vite reports a successful bind. The client itself performs CRUD requests directly against the live backend; no third-party service or production data is used.

## Handoff and limits

E4-S2 provides an isolated integration finding with service logs. Failures are returned as quality findings for the later bounded repair and acceptance-decision stories to route.
