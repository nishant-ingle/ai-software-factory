package dev.softwarefactory.runs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** Runs a known, fixed command in a generated project and bounds both time and retained output. */
public class CommandCheckRunner {
    private static final int MAX_LOG_CHARS = 32_000;
    private final Duration timeout;

    public CommandCheckRunner(Duration timeout) { this.timeout = timeout; }

    public CheckResult run(String name, String command, Path directory) {
        return run(name, command, directory, java.util.Map.of());
    }

    public CheckResult run(String name, String command, Path directory, java.util.Map<String, String> environment) {
        long start = System.nanoTime();
        Process process = null;
        try {
            ProcessBuilder builder = GeneratedProcessEnvironment.removeSecrets(
                    new ProcessBuilder("sh", "-c", command).directory(directory.toFile()).redirectErrorStream(true));
            builder.environment().putAll(environment);
            process = builder.start();
            Process running = process;
            java.util.concurrent.CompletableFuture<byte[]> output = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try (var stream = running.getInputStream(); var captured = new java.io.ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192]; int read;
                    while ((read = stream.read(buffer)) >= 0) {
                        if (captured.size() < MAX_LOG_CHARS * 4) captured.write(buffer, 0, Math.min(read, MAX_LOG_CHARS * 4 - captured.size()));
                    }
                    return captured.toByteArray();
                }
                catch (IOException error) { return ("Could not read check output: " + error.getMessage()).getBytes(StandardCharsets.UTF_8); }
            });
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) terminate(process);
            process.waitFor(2, TimeUnit.SECONDS);
            byte[] outputBytes;
            try { outputBytes = output.get(2, TimeUnit.SECONDS); }
            catch (Exception outputError) { outputBytes = "[output unavailable after process termination]".getBytes(StandardCharsets.UTF_8); }
            String log = new String(outputBytes, StandardCharsets.UTF_8);
            boolean truncated = log.length() > MAX_LOG_CHARS;
            if (truncated) log = log.substring(0, MAX_LOG_CHARS) + "\n[output truncated]";
            int exit = finished ? process.exitValue() : -1;
            CheckStatus status = !finished ? CheckStatus.FAIL : exit == 0 ? CheckStatus.PASS : CheckStatus.FAIL;
            return new CheckResult(name, "QUALITY", command, status, exit, Duration.ofNanos(System.nanoTime() - start).toMillis(), log, truncated,
                    !finished ? "Check timed out after " + timeout : exit == 0 ? "Check passed" : "Command exited with code " + exit);
        } catch (InterruptedException interrupted) {
            if (process != null) terminate(process);
            Thread.currentThread().interrupt();
            CheckStatus status = process == null ? CheckStatus.NOT_RUN : CheckStatus.FAIL;
            return new CheckResult(name, "QUALITY", command, status, -1, Duration.ofNanos(System.nanoTime() - start).toMillis(),
                    "", false, process == null ? "Could not start command before interruption." : "Check was interrupted while running.");
        } catch (Exception error) {
            if (process != null) terminate(process);
            CheckStatus status = process == null ? CheckStatus.NOT_RUN : CheckStatus.FAIL;
            return new CheckResult(name, "QUALITY", command, status, -1, Duration.ofNanos(System.nanoTime() - start).toMillis(),
                    "", false, (process == null ? "Could not run command: " : "Command failed while running: ") + error.getMessage());
        }
    }

    private void terminate(Process process) {
        try {
            process.descendants().forEach(child -> {
                try { child.destroyForcibly(); } catch (RuntimeException ignored) { }
            });
        } catch (RuntimeException ignored) { }
        try { process.destroyForcibly(); } catch (RuntimeException ignored) { }
    }

    public enum CheckStatus { PASS, FAIL, NOT_RUN }
    public record CheckResult(String name, String stage, String command, CheckStatus status, int exitCode, long durationMillis,
            String log, boolean truncated, String summary) {}
}
