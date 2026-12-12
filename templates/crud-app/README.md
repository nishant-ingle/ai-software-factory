# Generated application workspace

This directory is the reproducible Spring Boot and React baseline for one factory run. E3A test files are preserved here before E3B implementation begins. The backend uses Spring Web, Validation, JDBC, Flyway migrations, and H2.

## Backend

```bash
mvn -f backend/pom.xml test
mvn -f backend/pom.xml spring-boot:run
```

The health endpoint is `GET http://localhost:8080/api/health`.

## Frontend

```bash
cd frontend
npm ci
npm run test:run
npm run build
npm run dev
```

## End-to-end tests

Run these commands from the project root:

```bash
npm ci
npm run test:e2e:list
npm run test:e2e
```

Playwright uses its configured web servers to start the backend and frontend. Install the browser binaries on the machine that runs the E2E suite with `npx playwright install chromium`.
