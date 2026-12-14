package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GeneratedAppE2ERunnerTest {
    @TempDir java.nio.file.Path workspace;

    @Test void refusesToPassWhenNoFeatureBrowserSuiteExists() throws Exception {
        Files.createDirectory(workspace.resolve("e2e"));

        var result = new GeneratedAppE2ERunner(Duration.ofSeconds(1)).run(workspace);

        assertEquals(CommandCheckRunner.CheckStatus.NOT_RUN, result.status());
        assertTrue(result.summary().contains("No feature-level Playwright tests"));
    }

    @Test void distinguishesBackendFailuresFromBrowserAndInfrastructureFailures() {
        assertEquals("BACKEND", GeneratedAppE2ERunner.owner("JdbcSQLSyntaxErrorException: table not found"));
        assertEquals("BACKEND", GeneratedAppE2ERunner.owner("HTTP 500 Internal Server Error"));
        assertEquals("BACKEND", GeneratedAppE2ERunner.owner("BACKEND: preload between 50 and 100 catalog records"));
        assertEquals("FRONTEND", GeneratedAppE2ERunner.owner("expect(locator).toBeVisible() failed"));
        assertEquals(null, GeneratedAppE2ERunner.owner("browser executable missing; run playwright install"));
        assertEquals(null, GeneratedAppE2ERunner.owner("timed out waiting for frontend server"));
        assertEquals(null, GeneratedAppE2ERunner.owner("unexpected Playwright runner failure with no app evidence"));
    }

    @Test void suppliesDistinctPortsAndDatabaseForEachGeneratedAppE2ERun() throws Exception {
        Files.createDirectory(workspace.resolve("e2e"));
        Files.writeString(workspace.resolve("e2e/smoke.spec.ts"), "// discoverable suite marker\n");
        Files.writeString(workspace.resolve("package.json"), """
                {"name":"runner-contract","version":"1.0.0","private":true,"type":"module",
                 "scripts":{"test:e2e":"node e2e/check-env.js"}}
                """);
        Files.writeString(workspace.resolve("package-lock.json"), """
                {"name":"runner-contract","version":"1.0.0","lockfileVersion":3,"requires":true,
                 "packages":{"":{"name":"runner-contract","version":"1.0.0"}}}
                """);
        Files.writeString(workspace.resolve("e2e/check-env.js"), """
                import { mkdirSync, writeFileSync } from 'node:fs';
                const values = {
                  backend: process.env.FACTORY_E2E_BACKEND_PORT,
                  frontend: process.env.FACTORY_E2E_FRONTEND_PORT,
                  api: process.env.FACTORY_APP_API_URL,
                  database: process.env.FACTORY_APP_DB_URL,
                };
                console.log('RUNNER_ENV:' + JSON.stringify(values));
                if (!values.backend || !values.frontend || !values.database
                    || values.api !== `http://127.0.0.1:${values.backend}`
                    || values.backend === values.frontend || values.backend === '8080' || values.frontend === '5173') {
                  process.exit(1);
                }
                mkdirSync('.factory/app-e2e-results', { recursive: true });
                writeFileSync('.factory/app-e2e-results/report.json', JSON.stringify({
                  stats: { expected: 1, skipped: 0, unexpected: 0, flaky: 0 },
                  suites: [{ title: 'smoke', specs: [{ title: 'renders', tests: [{ status: 'expected' }] }] }],
                }));
                """);

        var first = new GeneratedAppE2ERunner(Duration.ofMinutes(1)).run(workspace);
        var second = new GeneratedAppE2ERunner(Duration.ofMinutes(1)).run(workspace);

        assertEquals(CommandCheckRunner.CheckStatus.PASS, first.status(), first.log());
        assertEquals(CommandCheckRunner.CheckStatus.PASS, second.status(), second.log());
        String firstDatabase = environmentValue(first.log(), "database");
        String secondDatabase = environmentValue(second.log(), "database");
        assertTrue(firstDatabase.startsWith("jdbc:h2:mem:factory_e2e_"));
        assertNotEquals(firstDatabase, secondDatabase);
        assertNotEquals(environmentValue(first.log(), "backend"), environmentValue(first.log(), "frontend"));
    }

    @Test void refusesZeroExitWhenFreshPlaywrightReportIsMissingEvenIfAStalePassExists() throws Exception {
        createRunnableProject("console.log('test command exited successfully without writing a report');");
        Path results = workspace.resolve(".factory/app-e2e-results");
        Files.createDirectories(results);
        Files.writeString(results.resolve("report.json"), passingReport());

        var result = new GeneratedAppE2ERunner(Duration.ofMinutes(1)).run(workspace);

        assertEquals(CommandCheckRunner.CheckStatus.FAIL, result.status());
        assertTrue(result.summary().contains("fresh Playwright JSON report"));
        assertTrue(Files.notExists(results.resolve("report.json")), "The stale report must be removed before running.");
    }

    @Test void refusesMalformedPlaywrightReportAfterZeroExit() throws Exception {
        createRunnableProject("import { mkdirSync, writeFileSync } from 'node:fs';\n"
                + "mkdirSync('.factory/app-e2e-results', { recursive: true });\n"
                + "writeFileSync('.factory/app-e2e-results/report.json', '{invalid');\n");

        var result = new GeneratedAppE2ERunner(Duration.ofMinutes(1)).run(workspace);

        assertEquals(CommandCheckRunner.CheckStatus.FAIL, result.status());
        assertTrue(result.summary().contains("report is invalid"));
    }

    private void createRunnableProject(String script) throws Exception {
        Files.createDirectory(workspace.resolve("e2e"));
        Files.writeString(workspace.resolve("e2e/smoke.spec.ts"), "// discoverable suite marker\n");
        Files.writeString(workspace.resolve("package.json"), """
                {"name":"runner-report-contract","version":"1.0.0","private":true,"type":"module",
                 "scripts":{"test:e2e":"node e2e/check-report.js"}}
                """);
        Files.writeString(workspace.resolve("package-lock.json"), """
                {"name":"runner-report-contract","version":"1.0.0","lockfileVersion":3,"requires":true,
                 "packages":{"":{"name":"runner-report-contract","version":"1.0.0"}}}
                """);
        Files.writeString(workspace.resolve("e2e/check-report.js"), script);
    }

    private String passingReport() {
        return "{\"stats\":{\"expected\":1,\"skipped\":0,\"unexpected\":0,\"flaky\":0},"
                + "\"suites\":[{\"specs\":[{\"tests\":[{\"status\":\"expected\"}]}]}]}";
    }

    private String environmentValue(String log, String name) {
        java.util.regex.Matcher output = java.util.regex.Pattern.compile("RUNNER_ENV:(\\{[^\\n]+})").matcher(log);
        if (!output.find()) throw new AssertionError("Runner did not expose its isolated environment in the test log: " + log);
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(output.group(1)).path(name).asText();
        } catch (Exception error) { throw new AssertionError("Runner environment log was not valid JSON", error); }
    }

    @Test void routesOneDeveloperAtATimeAndRechecksBothForMultipleDefects() {
        var backend = new CommandCheckRunner.CheckResult("generated-app-e2e", "QUALITY", "playwright",
                CommandCheckRunner.CheckStatus.FAIL, 1, 10, "SQLSyntaxErrorException table missing", false, "failed");
        var frontend = new CommandCheckRunner.CheckResult("frontend", "QUALITY", "vitest",
                CommandCheckRunner.CheckStatus.FAIL, 1, 10, "component assertion failed", false, "failed");
        var infra = new CommandCheckRunner.CheckResult("generated-app-e2e", "QUALITY", "playwright",
                CommandCheckRunner.CheckStatus.NOT_RUN, -1, 10, "Playwright browser executable missing", false, "setup failed");

        assertEquals("BACKEND", QualityStageHandler.repairOwner(java.util.List.of(backend, frontend)));
        assertEquals("FRONTEND", QualityStageHandler.repairOwner(java.util.List.of(frontend)));
        assertEquals(null, QualityStageHandler.repairOwner(java.util.List.of(infra)));
    }
}
