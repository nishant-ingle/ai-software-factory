package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class GeneratedProcessEnvironmentTest {
    @Test
    void removesCredentialVariablesButKeepsBuildEnvironment() {
        ProcessBuilder process = new ProcessBuilder("sh", "-c", "true");
        process.environment().put("OPENAI_API_KEY", "secret");
        process.environment().put("AWS_ACCESS_KEY_ID", "secret");
        process.environment().put("GITHUB_TOKEN", "secret");
        process.environment().put("FACTORY_DB_PASSWORD", "secret");
        process.environment().put("PATH", "/usr/bin");
        process.environment().put("JAVA_HOME", "/jdk");

        GeneratedProcessEnvironment.removeSecrets(process);

        assertFalse(process.environment().containsKey("OPENAI_API_KEY"));
        assertFalse(process.environment().containsKey("AWS_ACCESS_KEY_ID"));
        assertFalse(process.environment().containsKey("GITHUB_TOKEN"));
        assertFalse(process.environment().containsKey("FACTORY_DB_PASSWORD"));
        assertEquals("/usr/bin", process.environment().get("PATH"));
        assertEquals("/jdk", process.environment().get("JAVA_HOME"));
    }
}
