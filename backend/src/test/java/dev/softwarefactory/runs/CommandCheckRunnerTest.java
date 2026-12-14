package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class CommandCheckRunnerTest {
    @Test void classifiesPassAndNonzeroExitAndRetainsCommandEvidence() throws Exception {
        var dir = Files.createTempDirectory("factory-check");
        var runner = new CommandCheckRunner(Duration.ofSeconds(2));
        assertEquals(CommandCheckRunner.CheckStatus.PASS, runner.run("ok", "printf passed", dir).status());
        var failed = runner.run("bad", "printf broken; exit 7", dir);
        assertEquals(CommandCheckRunner.CheckStatus.FAIL, failed.status());
        assertEquals(7, failed.exitCode());
        assertTrue(failed.log().contains("broken"));
    }

    @Test void classifiesTimeoutAndMissingCommandAsNotRun() throws Exception {
        var dir = Files.createTempDirectory("factory-check");
        var timeout = new CommandCheckRunner(Duration.ofMillis(100)).run("slow", "sleep 5", dir);
        assertEquals(CommandCheckRunner.CheckStatus.FAIL, timeout.status());
        assertTrue(timeout.summary().contains("timed out"));
        var missing = new CommandCheckRunner(Duration.ofSeconds(1)).run("missing", "", dir.resolve("missing"));
        assertEquals(CommandCheckRunner.CheckStatus.NOT_RUN, missing.status());
    }

    @Test void drainsLargeProcessOutputWithoutRetainingUnboundedLogs() throws Exception {
        var result = new CommandCheckRunner(Duration.ofSeconds(5)).run("large", "yes x | head -c 1000000", Files.createTempDirectory("factory-check"));
        assertEquals(CommandCheckRunner.CheckStatus.PASS, result.status());
        assertTrue(result.truncated());
        assertTrue(result.log().length() < 33_000);
    }

    @Test void suppliesIsolatedEnvironmentOverridesToGeneratedProjectCommands() throws Exception {
        var result = new CommandCheckRunner(Duration.ofSeconds(2)).run("env", "printf %s \"$FACTORY_E2E_FRONTEND_PORT\"",
                Files.createTempDirectory("factory-check"), java.util.Map.of("FACTORY_E2E_FRONTEND_PORT", "54321"));
        assertEquals(CommandCheckRunner.CheckStatus.PASS, result.status());
        assertEquals("54321", result.log());
    }
}
