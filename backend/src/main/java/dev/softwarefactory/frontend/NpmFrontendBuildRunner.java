package dev.softwarefactory.frontend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Installs locked frontend dependencies, runs authored Vitest checks, and builds the React app. */
@Component
public class NpmFrontendBuildRunner implements FrontendBuildRunner {
    private static final String LOG = ".factory/frontend-build.log";
    private static final int LOG_TAIL_CHARS = 16_000;
    private final String executable;
    private final Duration timeout;

    public NpmFrontendBuildRunner(@Value("${factory.frontend.npm-executable:npm}") String executable,
            @Value("${factory.frontend.command-timeout:PT5M}") Duration timeout) {
        this.executable = executable;
        this.timeout = timeout;
    }

    @Override
    public FrontendBuildResult run(Path workspace) {
        long start = System.nanoTime();
        Path log = workspace.resolve(LOG);
        List<List<String>> commands = List.of(
                List.of(executable, "--prefix", "frontend", "ci", "--no-audit", "--no-fund"),
                List.of(executable, "--prefix", "frontend", "run", "test:run"),
                List.of(executable, "--prefix", "frontend", "run", "build"));
        String commandLabel = String.join(" && ", commands.stream().map(parts -> String.join(" ", parts)).toList());
        Process process = null;
        try {
            Path metadata = log.getParent();
            if (Files.isSymbolicLink(metadata) || Files.isSymbolicLink(log)) {
                return result(false, -1, start, commandLabel, "Frontend build log path is unsafe.", false);
            }
            Files.createDirectories(metadata);
            Files.writeString(log, "Frontend checks started.\n", StandardCharsets.UTF_8);
            for (List<String> command : commands) {
                Files.writeString(log, "\n$ " + String.join(" ", command) + "\n", StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.APPEND);
                process = dev.softwarefactory.runs.GeneratedProcessEnvironment.removeSecrets(
                        new ProcessBuilder(command).directory(workspace.toFile()).redirectErrorStream(true)
                                .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))).start();
                if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                    process.descendants().forEach(ProcessHandle::destroy);
                    process.destroy();
                    if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly();
                    return result(false, 124, start, commandLabel,
                            "Frontend command timed out after " + timeout.toSeconds() + " seconds. Log: " + LOG + "\n" + readTail(log), true);
                }
                int exit = process.exitValue();
                if (exit != 0) {
                    return result(false, exit, start, commandLabel,
                            "Frontend command failed: " + String.join(" ", command) + ". Log: " + LOG + "\n" + readTail(log), false);
                }
            }
            return result(true, 0, start, commandLabel, "Dependency install, Vitest suite, and Vite production build passed.", false);
        } catch (IOException error) {
            if (process != null && process.isAlive()) process.destroyForcibly();
            return result(false, -1, start, commandLabel, "Could not start npm. Verify the configured npm executable.", false);
        } catch (InterruptedException error) {
            if (process != null && process.isAlive()) process.destroyForcibly();
            Thread.currentThread().interrupt();
            return result(false, 130, start, commandLabel, "Frontend build was interrupted.", false);
        }
    }

    private String readTail(Path log) {
        try {
            String contents = Files.readString(log, StandardCharsets.UTF_8);
            return contents.length() <= LOG_TAIL_CHARS ? contents : contents.substring(contents.length() - LOG_TAIL_CHARS);
        } catch (IOException ignored) {
            return "No frontend output log was available.";
        }
    }

    private FrontendBuildResult result(boolean passed, int exitCode, long start, String command, String details, boolean timedOut) {
        return new FrontendBuildResult(passed, exitCode, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
                command, details, timedOut);
    }
}
