package dev.softwarefactory.backend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Runs the generated backend's JUnit suite from the run root and retains a bounded log artifact. */
@Component
public class MavenBackendBuildRunner implements BackendBuildRunner {
    private static final String LOG = ".factory/backend-build.log";
    private static final int LOG_TAIL_CHARS = 16_000;
    private final String executable;
    private final Duration timeout;

    public MavenBackendBuildRunner(@Value("${factory.backend.maven-executable:mvn}") String executable,
            @Value("${factory.backend.build-timeout:PT5M}") Duration timeout) {
        this.executable = executable;
        this.timeout = timeout;
    }

    @Override
    public BackendBuildResult run(Path workspace) {
        long start = System.nanoTime();
        String command = executable + " -B -f backend/pom.xml test";
        Path log = workspace.resolve(LOG);
        Process process = null;
        try {
            Path metadata = log.getParent();
            if (Files.isSymbolicLink(metadata) || Files.isSymbolicLink(log)) {
                return result(false, -1, start, command, "Backend build log path is unsafe.", false);
            }
            Files.createDirectories(metadata);
            process = dev.softwarefactory.runs.GeneratedProcessEnvironment.removeSecrets(
                    new ProcessBuilder(executable, "-B", "-f", "backend/pom.xml", "test")
                            .directory(workspace.toFile()).redirectErrorStream(true).redirectOutput(log.toFile())).start();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.descendants().forEach(ProcessHandle::destroy);
                process.destroy();
                if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly();
                return result(false, 124, start, command,
                        "Maven test timed out after " + timeout.toSeconds() + " seconds. Log: " + LOG + "\n" + readTail(log), true);
            }
            int exit = process.exitValue();
            String tail = readTail(log);
            return result(exit == 0, exit, start, command, exit == 0 ? "Maven test passed." : "Maven test failed. Log: " + LOG + "\n" + tail, false);
        } catch (IOException error) {
            if (process != null && process.isAlive()) process.destroyForcibly();
            return result(false, -1, start, command, "Could not start Maven. Verify the configured Maven executable.", false);
        } catch (InterruptedException error) {
            if (process != null && process.isAlive()) process.destroyForcibly();
            Thread.currentThread().interrupt();
            return result(false, 130, start, command, "Maven test was interrupted.", false);
        }
    }

    private String readTail(Path log) {
        try {
            String contents = Files.readString(log, StandardCharsets.UTF_8);
            return contents.length() <= LOG_TAIL_CHARS ? contents : contents.substring(contents.length() - LOG_TAIL_CHARS);
        } catch (IOException ignored) {
            return "No Maven output log was available.";
        }
    }

    private BackendBuildResult result(boolean passed, int exitCode, long start, String command, String details, boolean timedOut) {
        return new BackendBuildResult(passed, exitCode, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
                command, details, timedOut);
    }
}
