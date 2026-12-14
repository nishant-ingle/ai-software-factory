package dev.softwarefactory.runs;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Executes the generated project's own backend and frontend test suites. */
@Component
public class QualityStageHandler implements GenerationStageHandler {
    private final ObjectMapper json;
    private final Duration timeout;
    private final CommandCheckRunner runner;
    private final IntegrationCheckRunner integration;
    private final GeneratedAppE2ERunner appE2E;

    public QualityStageHandler(ObjectMapper json, @Value("${factory.quality.check-timeout:PT5M}") Duration timeout) {
        this.json = json; this.timeout = timeout; this.runner = new CommandCheckRunner(timeout);
        this.integration = new IntegrationCheckRunner(json, timeout);
        this.appE2E = new GeneratedAppE2ERunner(timeout);
    }

    @Override public Stage stage() { return Stage.QUALITY; }

    @Override public StageResult execute(UUID runId, Path workspace, int attempt, StageResult repairContext) {
        List<CommandCheckRunner.CheckResult> checks = new ArrayList<>();
        check(workspace, "backend", "mvn -B test", Path.of("backend"), checks);
        check(workspace, "frontend", "npm run test:run", Path.of("frontend"), checks);
        checks.add(integration.run(workspace));
        checks.add(appE2E.run(workspace));
        try {
            Path factoryDirectory = workspace.resolve(".factory").normalize();
            if (!factoryDirectory.startsWith(workspace.normalize()) || Files.isSymbolicLink(factoryDirectory)) throw new IOException("unsafe evidence directory");
            Path report = workspace.resolve(".factory/quality-checks.json").normalize();
            if (!report.startsWith(workspace.normalize())) throw new IOException("invalid report path");
            Files.createDirectories(report.getParent());
            json.writerWithDefaultPrettyPrinter().writeValue(report.toFile(), checks);
        } catch (IOException error) {
            return new StageResult(false, "Quality check results could not be saved: " + error.getMessage(), null, "Persist quality check evidence");
        }
        List<CommandCheckRunner.CheckResult> failed = checks.stream().filter(c -> c.status() != CommandCheckRunner.CheckStatus.PASS).toList();
        if (failed.isEmpty()) return new StageResult(true, "Backend, frontend, integration, and generated-app browser E2E checks passed. Evidence: .factory/quality-checks.json", null, null);
        String details = failed.stream().map(c -> c.name() + " " + c.status() + ": " + c.summary() + "\n" + c.log()).reduce((a,b) -> a + "\n" + b).orElse("Unknown check failure");
        String owner = repairOwner(failed);
        return new StageResult(false, details.substring(0, Math.min(8000, details.length())), owner,
                failed.stream().map(c -> c.name() + " (" + c.stage() + ")").reduce((a,b) -> a + ", " + b).orElse("Quality checks"));
    }

    static String repairOwner(List<CommandCheckRunner.CheckResult> failed) {
        java.util.Set<String> owners = failed.stream().map(c -> switch (c.name()) {
            case "backend" -> "BACKEND";
            case "frontend" -> "FRONTEND";
            case "integration" -> IntegrationCheckRunner.owner(c.log());
            case "generated-app-e2e" -> GeneratedAppE2ERunner.owner(c.log());
            default -> null;
        }).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        // Repair one owner at a time; the complete suite reruns after each repair, so a second
        // independent frontend/backend defect is routed on the next bounded quality iteration.
        return owners.contains("BACKEND") ? "BACKEND" : owners.contains("FRONTEND") ? "FRONTEND" : null;
    }

    private void check(Path root, String name, String command, Path relative, List<CommandCheckRunner.CheckResult> results) {
        Path directory = root.resolve(relative).normalize();
        if (!directory.startsWith(root.normalize()) || !Files.isDirectory(directory)) {
            results.add(new CommandCheckRunner.CheckResult(name, "QUALITY", command, CommandCheckRunner.CheckStatus.NOT_RUN, -1, 0, "", false,
                    "Required project directory is missing: " + relative));
        } else results.add(runner.run(name, command, directory));
    }
}
