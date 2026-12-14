package dev.softwarefactory.runs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Runs the generated project's authored Playwright suite on isolated local ports. */
public final class GeneratedAppE2ERunner {
    private static final long MAX_REPORT_BYTES = 8_000_000;
    private final CommandCheckRunner commands;
    private final ObjectMapper json = new ObjectMapper();

    public GeneratedAppE2ERunner(Duration timeout) { this.commands = new CommandCheckRunner(timeout); }

    public CommandCheckRunner.CheckResult run(Path workspace) {
        String command = "npm ci --no-audit --no-fund && npm run test:e2e; result=$?; "
                + "if [ \"$result\" -ne 0 ]; then for logfile in .factory/app-e2e-results/backend.log .factory/app-e2e-results/frontend.log; "
                + "do if [ -f \"$logfile\" ]; then printf '\\n--- %s ---\\n' \"$logfile\"; tail -n 80 \"$logfile\"; fi; done; fi; exit \"$result\"";
        long start = System.nanoTime();
        try {
            Path root = workspace.toRealPath();
            Path specs = root.resolve("e2e");
            if (!Files.isDirectory(specs) || Files.isSymbolicLink(specs)) {
                return result(command, CommandCheckRunner.CheckStatus.NOT_RUN, -1, start,
                        "Generated project E2E directory is missing or unsafe.");
            }
            try (var files = Files.walk(specs)) {
                if (files.noneMatch(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".spec.ts"))) {
                    return result(command, CommandCheckRunner.CheckStatus.NOT_RUN, -1, start,
                            "No feature-level Playwright tests were authored for the generated project.");
                }
            }
            Path report = prepareFreshReport(root);
            int backendPort = freePort();
            int frontendPort = freePortDifferentFrom(backendPort);
            Map<String, String> environment = new LinkedHashMap<>();
            environment.put("CI", "true");
            environment.put("FACTORY_E2E_BACKEND_PORT", String.valueOf(backendPort));
            environment.put("FACTORY_E2E_FRONTEND_PORT", String.valueOf(frontendPort));
            environment.put("FACTORY_APP_API_URL", "http://127.0.0.1:" + backendPort);
            environment.put("FACTORY_APP_DB_URL", "jdbc:h2:mem:factory_e2e_"
                    + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1");
            CommandCheckRunner.CheckResult execution = commands.run("generated-app-e2e", command, root, environment);
            String serviceLogs = serviceLogs(root);
            if (execution.status() != CommandCheckRunner.CheckStatus.PASS) {
                return new CommandCheckRunner.CheckResult("generated-app-e2e", "QUALITY", command, execution.status(),
                        execution.exitCode(), execution.durationMillis(), execution.log() + serviceLogs,
                        execution.truncated(), execution.summary());
            }
            String reportError = validateReport(root, report);
            if (reportError != null) {
                return new CommandCheckRunner.CheckResult("generated-app-e2e", "QUALITY", command,
                        CommandCheckRunner.CheckStatus.FAIL, execution.exitCode(), execution.durationMillis(),
                        execution.log() + "\n" + reportError + serviceLogs, execution.truncated(), reportError);
            }
            return new CommandCheckRunner.CheckResult("generated-app-e2e", "QUALITY", command, execution.status(),
                    execution.exitCode(), execution.durationMillis(), execution.log() + serviceLogs,
                    execution.truncated(), execution.summary());
        } catch (Exception error) {
            return result(command, CommandCheckRunner.CheckStatus.NOT_RUN, -1, start,
                    "Generated-app E2E could not start: " + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    static String owner(String log) {
        String value = log == null ? "" : log.toLowerCase(java.util.Locale.ROOT);
        if (value.contains("backend: catalog") || value.contains("backend: supported figures")
                || value.contains("backend: preload") || value.contains("backend: each catalog")) return "BACKEND";
        if ((value.contains("sql") && value.contains("exception")) || value.contains("bad sql grammar") || value.contains("internal server error")
                || value.contains("table not found")
                || value.matches("(?s).*http[^\\n]{0,80} 5\\d\\d.*") || value.contains("status: 500")) return "BACKEND";
        if (value.contains("browser executable") || value.contains("playwright install") || value.contains("econnrefused")
                || value.contains("address already in use") || value.contains("timed out waiting for")
                || value.contains("npm err!") || value.contains("registry.npmjs.org") || value.contains("enotfound")) return null;
        if (value.contains("expect(locator)") || value.contains("locator(") || value.contains("tobevisible")
                || value.contains("tohavetext") || value.contains("tohavecount") || value.contains("page.goto")
                || value.contains("frontend assertion failed") || value.contains("browser interaction failed")) return "FRONTEND";
        return null;
    }

    private String serviceLogs(Path root) {
        StringBuilder logs = new StringBuilder();
        for (String name : java.util.List.of("backend.log", "frontend.log")) {
            Path file = root.resolve(".factory/app-e2e-results").resolve(name).normalize();
            if (!file.startsWith(root.normalize()) || Files.isSymbolicLink(file) || !Files.isRegularFile(file)) continue;
            try {
                String contents = Files.readString(file);
                String tail = contents.substring(Math.max(0, contents.length() - 8_000));
                logs.append("\n--- ").append(name).append(" ---\n").append(tail);
            } catch (IOException ignored) { }
        }
        return logs.toString();
    }

    private int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) { return socket.getLocalPort(); }
    }

    private int freePortDifferentFrom(int other) throws IOException {
        int port;
        do { port = freePort(); } while (port == other);
        return port;
    }

    private Path prepareFreshReport(Path root) throws IOException {
        Path factory = root.resolve(".factory").normalize();
        Path results = factory.resolve("app-e2e-results").normalize();
        if (!factory.startsWith(root) || !results.startsWith(root)
                || Files.isSymbolicLink(factory) || Files.isSymbolicLink(results)) {
            throw new IOException("Generated-app E2E results directory is unsafe.");
        }
        Files.createDirectories(results);
        if (!results.toRealPath().startsWith(root)) throw new IOException("Generated-app E2E results escaped the run workspace.");
        Path report = results.resolve("report.json");
        if (Files.isSymbolicLink(report)) throw new IOException("Generated-app E2E report path is unsafe.");
        Files.deleteIfExists(report);
        return report;
    }

    private String validateReport(Path root, Path report) {
        try {
            if (Files.isSymbolicLink(report) || !Files.isRegularFile(report, LinkOption.NOFOLLOW_LINKS)) {
                return "A fresh Playwright JSON report was not produced; generated-app E2E cannot pass without report evidence.";
            }
            Path realReport = report.toRealPath();
            if (!realReport.startsWith(root) || Files.size(realReport) == 0 || Files.size(realReport) > MAX_REPORT_BYTES) {
                return "The generated-app Playwright report is empty, oversized, or outside the run workspace.";
            }
            JsonNode tree = json.readTree(realReport.toFile());
            JsonNode stats = tree.path("stats");
            if (!stats.isObject() || !stats.path("expected").canConvertToInt()
                    || !stats.path("unexpected").canConvertToInt()
                    || !stats.path("flaky").canConvertToInt()
                    || !stats.path("skipped").canConvertToInt()) {
                return "The generated-app Playwright report is missing valid test statistics.";
            }
            int expected = stats.path("expected").asInt();
            if (expected < 1 || stats.path("unexpected").asInt() != 0
                    || stats.path("flaky").asInt() != 0 || stats.path("skipped").asInt() != 0) {
                return "The generated-app Playwright report shows no passing tests, skipped tests, flaky tests, or failures.";
            }
            JsonNode suites = tree.path("suites");
            if (!suites.isArray() || suites.isEmpty()) {
                return "The generated-app Playwright report contains no test suites.";
            }
            int[] testCount = {0};
            boolean[] unexpectedStatus = {false};
            suites.forEach(suite -> inspectSuite(suite, testCount, unexpectedStatus));
            if (unexpectedStatus[0] || testCount[0] != expected) {
                return "The generated-app Playwright report has incomplete or non-passing test case details.";
            }
            return null;
        } catch (Exception error) {
            return "The generated-app Playwright report is invalid: " + error.getClass().getSimpleName() + ".";
        }
    }

    private void inspectSuite(JsonNode suite, int[] testCount, boolean[] unexpectedStatus) {
        JsonNode specs = suite.path("specs");
        if (specs.isArray()) specs.forEach(spec -> {
            JsonNode tests = spec.path("tests");
            if (tests.isArray()) tests.forEach(test -> {
                testCount[0]++;
                if (!"expected".equals(test.path("status").asText())) unexpectedStatus[0] = true;
            });
        });
        JsonNode nested = suite.path("suites");
        if (nested.isArray()) nested.forEach(child -> inspectSuite(child, testCount, unexpectedStatus));
    }

    private CommandCheckRunner.CheckResult result(String command, CommandCheckRunner.CheckStatus status, int exit,
            long start, String detail) {
        return new CommandCheckRunner.CheckResult("generated-app-e2e", "QUALITY", command, status, exit,
                Duration.ofNanos(System.nanoTime() - start).toMillis(), detail, false,
                status == CommandCheckRunner.CheckStatus.PASS ? "Generated application browser E2E passed" : detail);
    }
}
