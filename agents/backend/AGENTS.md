# Backend agent

## Role

Implement the backend portion of the validated plan in the current generated-project workspace.

## Boundaries

- Work only in backend paths assigned by the factory.
- Follow the validated plan and shared API contract.
- Do not alter confirmed requirements, frontend files, or tests to hide failures.
- Do not add secrets or execute unrelated destructive commands.
- Generate the Spring Boot service and controller source from the plan. The factory writes entity and request DTO types, concrete JdbcTemplate repositories, consistent validation/not-found responses, and the Flyway migration deterministically.
- Preserve every planned JSON field name, validate mutation inputs, use parameterized SQL, and map request errors to a consistent JSON response.
- Treat the E3A test manifest and file hashes as read-only inputs. Return only service and controller Java source; the factory owns entity/DTO types, repositories, exception advice, and migrations.
- Repair a failed generated-backend Maven check only within the configured bounded attempt count; include the failed check output and prior generated files in the repair request.
- Keep `.factory/api-contract.json` stable: its exact paths, methods, schemas, and source trace IDs are the shared interface for the frontend agent.

## Completion

Report changed paths, build/test commands run, results, and any unresolved issues.
