package dev.softwarefactory.preflight;

import dev.softwarefactory.preflight.PreflightReport.EnvironmentCheck;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Checks the exact local build tools and template needed by generated projects. */
@Component
public class PreflightEnvironmentChecker {
    private static final Pattern VERSION = Pattern.compile("(?i)(?:version\\s+\\\"?|apache maven\\s+|^v?)(\\d+(?:\\.\\d+){0,3})");
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(8);

    private final Path templateRoot;
    private final String javaExecutable;
    private final String mavenExecutable;
    private final String nodeExecutable;
    private final String npmExecutable;

    public PreflightEnvironmentChecker(
            @Value("${factory.workspace.template-root:../templates/crud-app}") String templateRoot,
            @Value("${java.home}/bin/java") String javaExecutable,
            @Value("${factory.backend.maven-executable:mvn}") String mavenExecutable,
            @Value("${factory.frontend.node-executable:node}") String nodeExecutable,
            @Value("${factory.frontend.npm-executable:npm}") String npmExecutable) {
        this.templateRoot = Path.of(templateRoot).toAbsolutePath().normalize();
        this.javaExecutable = javaExecutable;
        this.mavenExecutable = mavenExecutable;
        this.nodeExecutable = nodeExecutable;
        this.npmExecutable = npmExecutable;
    }

    public List<EnvironmentCheck> check() {
        List<EnvironmentCheck> checks = new ArrayList<>();
        checks.add(command("Java", javaExecutable, "-version", 21));
        checks.add(command("Maven", mavenExecutable, "-version", 3));
        checks.add(command("Node.js", nodeExecutable, "--version", 20));
        checks.add(command("npm", npmExecutable, "--version", 1));
        checks.add(file("Generated-app backend template", templateRoot.resolve("backend/pom.xml")));
        checks.add(file("Generated-app frontend template", templateRoot.resolve("frontend/package.json")));
        checks.add(file("Generated-app frontend lockfile", templateRoot.resolve("frontend/package-lock.json")));
        return List.copyOf(checks);
    }

    private EnvironmentCheck file(String name, Path path) {
        boolean available = Files.isRegularFile(path) && !Files.isSymbolicLink(path);
        return new EnvironmentCheck(name, available ? "PASS" : "FAIL",
                available ? "Required template file is available." : "Required template file is missing from the current setup.");
    }

    private EnvironmentCheck command(String name, String executable, String argument, int minimumMajor) {
        Process process = null;
        try {
            process = new ProcessBuilder(executable, argument).redirectErrorStream(true).start();
            byte[] output;
            try (var stream = process.getInputStream()) { output = stream.readNBytes(4096); }
            if (!process.waitFor(COMMAND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return new EnvironmentCheck(name, "FAIL", "The version check timed out.");
            }
            if (process.exitValue() != 0) return new EnvironmentCheck(name, "FAIL", "The required command is unavailable or returned an error.");
            String version = new String(output, StandardCharsets.UTF_8);
            Matcher matcher = VERSION.matcher(version);
            if (!matcher.find()) return new EnvironmentCheck(name, "FAIL", "The command did not report a recognizable version.");
            int major = Integer.parseInt(matcher.group(1).split("\\.")[0]);
            if (major < minimumMajor) return new EnvironmentCheck(name, "FAIL",
                    "Version " + matcher.group(1) + " is older than the required major version " + minimumMajor + ".");
            return new EnvironmentCheck(name, "PASS", "Version " + matcher.group(1) + " is available.");
        } catch (IOException error) {
            return new EnvironmentCheck(name, "FAIL", "The required command is not available in the factory environment.");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroyForcibly();
            return new EnvironmentCheck(name, "FAIL", "The version check was interrupted.");
        }
    }
}
