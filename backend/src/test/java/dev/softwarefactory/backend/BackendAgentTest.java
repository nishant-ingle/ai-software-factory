package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentProfileLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackendAgentTest {
    @TempDir Path temp;

    @Test
    void loadsSharedAndBackendRoleInstructionsAndValidatesModelOutput() throws Exception {
        ObjectMapper json = new ObjectMapper();
        AtomicReference<String> systemPrompt = new AtomicReference<>();
        BackendAgent agent = agent(json, (system, user) -> {
            systemPrompt.set(system);
            assertTrue(user.contains("openApiContract"));
            assertTrue(user.contains("prewrittenBackendTests"));
            return generation(json, GeneratedBookFixture.generatedAgentFiles());
        });

        BackendGeneration result = agent.generate(GeneratedBookFixture.plan(), new BackendApiContractWriter(json).create(
                        GeneratedBookFixture.plan()), Map.of(GeneratedBookFixture.TEST_PATH, GeneratedBookFixture.integrationTest()), Map.of(), null);

        assertEquals(4, result.files().size());
        var merged = new java.util.HashMap<>(new BackendSourceValidator().merge(Map.of(), result.files()));
        merged.put("backend/src/main/java/generated/app/book/BookRepository.java",
                new BackendRepositoryWriter().create(GeneratedBookFixture.plan().entities().getFirst()));
        merged.put(BackendSourceValidator.MIGRATION, new BackendMigrationWriter().create(GeneratedBookFixture.plan()));
        merged.put("backend/src/main/java/generated/app/ApiExceptionHandler.java", new BackendExceptionHandlerWriter().create());
        new BackendSourceValidator().validateComplete(GeneratedBookFixture.plan(), merged);
        assertTrue(systemPrompt.get().contains("Shared backend agent test instructions."));
        assertTrue(systemPrompt.get().contains("Backend role test profile."));
        assertTrue(systemPrompt.get().contains("Do not modify tests"));
        assertTrue(systemPrompt.get().contains("exactly one controller handler"));
        assertTrue(systemPrompt.get().contains("initialize that data idempotently at application startup"));
    }

    @Test
    void rejectsAnAttemptToWriteIntoFrontendOrEmbedASecret() throws Exception {
        ObjectMapper json = new ObjectMapper();
        BackendAgent wrongPath = agent(json, (system, user) -> """
                {"schemaVersion":"1.0","files":[{"path":"frontend/src/App.jsx","contents":"export default function App() {}"}]}
                """);
        assertThrows(IllegalArgumentException.class, () -> new BackendSourceValidator().validateDelta(wrongPath.generate(
                GeneratedBookFixture.plan(), new BackendApiContractWriter(json).create(GeneratedBookFixture.plan()),
                Map.of("test.java", "test"), Map.of(), null).files()));

        BackendAgent secret = agent(json, (system, user) -> """
                {"schemaVersion":"1.0","files":[{"path":"backend/src/main/resources/db/migration/V1__generated_schema.sql","contents":"-- sk-abcdefghijklmnopqrstuvwxyz0123456789"}]}
                """);
        assertThrows(IllegalArgumentException.class, () -> new BackendSourceValidator().validateDelta(secret.generate(
                GeneratedBookFixture.plan(), new BackendApiContractWriter(json).create(GeneratedBookFixture.plan()),
                Map.of("test.java", "test"), Map.of(), null).files()));
    }

    @Test
    void asksForOneFormatCorrectionWhenTheModelReturnsMalformedJson() throws Exception {
        ObjectMapper json = new ObjectMapper();
        AtomicInteger calls = new AtomicInteger();
        BackendAgent agent = agent(json, (system, user) -> calls.getAndIncrement() == 0
                ? "{not valid json"
                : generation(json, GeneratedBookFixture.generatedAgentFiles()));

        BackendGeneration result = agent.generate(GeneratedBookFixture.plan(),
                new BackendApiContractWriter(json).create(GeneratedBookFixture.plan()),
                Map.of(GeneratedBookFixture.TEST_PATH, GeneratedBookFixture.integrationTest()), Map.of(), null);

        assertEquals(2, calls.get());
        assertEquals(4, result.files().size());
    }

    @Test
    void includesRejectedResponseAndSchemaErrorInCorrectionPrompt() throws Exception {
        ObjectMapper json = new ObjectMapper();
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<String> correctionPrompt = new AtomicReference<>();
        String invalid = "{\"schemaVersion\":\"1.0\",\"files\":[],\"extra\":true}";
        BackendAgent agent = agent(json, (system, user) -> {
            if (calls.getAndIncrement() == 0) return invalid;
            correctionPrompt.set(user);
            return generation(json, GeneratedBookFixture.generatedAgentFiles());
        });

        BackendGeneration result = agent.generate(GeneratedBookFixture.plan(),
                new BackendApiContractWriter(json).create(GeneratedBookFixture.plan()),
                Map.of(GeneratedBookFixture.TEST_PATH, GeneratedBookFixture.integrationTest()), Map.of(), null);

        assertEquals(2, calls.get());
        assertEquals(4, result.files().size());
        assertTrue(correctionPrompt.get().contains(invalid));
        assertTrue(correctionPrompt.get().contains("Unrecognized field"));
    }

    private BackendAgent agent(ObjectMapper json, dev.softwarefactory.agents.AgentModel model) throws Exception {
        Path root = temp.resolve("agents");
        Files.createDirectories(root.resolve("backend"));
        Files.writeString(root.resolve("backend/AGENTS.md"), "Backend role test profile.");
        Path shared = temp.resolve("AGENTS.md");
        Files.writeString(shared, "Shared backend agent test instructions.");
        return new BackendAgent(model, new AgentProfileLoader(root.toString(), shared.toString()), json);
    }

    private String generation(ObjectMapper json, Map<String, String> files) {
        try {
            return json.writeValueAsString(new BackendGeneration("1.0", files.entrySet().stream()
                    .map(entry -> new BackendGeneration.GeneratedFile(entry.getKey(), entry.getValue())).toList()));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
