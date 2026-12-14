package dev.softwarefactory.frontend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.backend.BackendApiContractWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FrontendAgentTest {
    @TempDir Path temp;

    @Test
    void loadsFrontendProfileAndPassesPlanContractTestsAndCurrentSources() throws Exception {
        ObjectMapper json = new ObjectMapper();
        Path agents = temp.resolve("agents");
        Files.createDirectories(agents.resolve("frontend"));
        Files.writeString(agents.resolve("frontend/AGENTS.md"), "Frontend role loaded.");
        Path shared = temp.resolve("AGENTS.md");
        Files.writeString(shared, "Shared rules loaded.");
        String response = json.writeValueAsString(new FrontendGeneration("1.0", List.of(
                new FrontendGeneration.GeneratedFile(GeneratedBookFrontendFixture.APP_PATH, GeneratedBookFrontendFixture.app()),
                new FrontendGeneration.GeneratedFile(GeneratedBookFrontendFixture.CSS_PATH, GeneratedBookFrontendFixture.css()))));
        AtomicReference<String> system = new AtomicReference<>();
        AtomicReference<String> user = new AtomicReference<>();
        FrontendAgent agent = new FrontendAgent((instructions, prompt) -> {
            system.set(instructions);
            user.set(prompt);
            return response;
        }, new AgentProfileLoader(agents.toString(), shared.toString()), json);
        var plan = GeneratedBookFrontendFixture.plan();
        var contract = new BackendApiContractWriter(json).create(plan);

        FrontendGeneration generation = agent.generate(plan, contract, Map.of("Library.test.jsx", "component test"),
                Map.of("frontend/src/App.jsx", "old source"), null);

        assertEquals(2, generation.files().size());
        assertTrue(system.get().contains("Shared rules loaded."));
        assertTrue(system.get().contains("Frontend role loaded."));
        assertTrue(user.get().contains("openApiContract"));
        assertTrue(user.get().contains("mandatoryUiOperationFlows"));
        assertTrue(user.get().contains("save edits to the selected item"));
        assertTrue(user.get().contains("prewrittenFrontendTests"));
        assertTrue(user.get().contains("existingGeneratedFrontendFiles"));
        assertTrue(user.get().contains("/api/books/{id}"));
    }

    @Test
    void rejectsMalformedAgentResponse() throws Exception {
        ObjectMapper json = new ObjectMapper();
        Path agents = temp.resolve("profiles");
        Files.createDirectories(agents.resolve("frontend"));
        Files.writeString(agents.resolve("frontend/AGENTS.md"), "Frontend role");
        Path shared = temp.resolve("shared.md");
        Files.writeString(shared, "Shared");
        FrontendAgent agent = new FrontendAgent((system, user) -> "{\"schemaVersion\":\"2.0\",\"files\":[]}" ,
                new AgentProfileLoader(agents.toString(), shared.toString()), json);

        assertThrows(FrontendAgentException.class, () -> agent.generate(GeneratedBookFrontendFixture.plan(),
                new BackendApiContractWriter(json).create(GeneratedBookFrontendFixture.plan()), Map.of(), Map.of(), null));
    }

    @Test
    void asksForOneCorrectionWhenTheModelReturnsAnInvalidResponseEnvelope() throws Exception {
        ObjectMapper json = new ObjectMapper();
        Path agents = temp.resolve("repair-profiles");
        Files.createDirectories(agents.resolve("frontend"));
        Files.writeString(agents.resolve("frontend/AGENTS.md"), "Frontend role");
        Path shared = temp.resolve("repair-shared.md");
        Files.writeString(shared, "Shared");
        String valid = json.writeValueAsString(new FrontendGeneration("1.0", List.of(
                new FrontendGeneration.GeneratedFile(GeneratedBookFrontendFixture.APP_PATH, GeneratedBookFrontendFixture.app()),
                new FrontendGeneration.GeneratedFile(GeneratedBookFrontendFixture.CSS_PATH, GeneratedBookFrontendFixture.css()))));
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<String> correctionPrompt = new AtomicReference<>();
        FrontendAgent agent = new FrontendAgent((system, user) -> {
            if (calls.getAndIncrement() == 0) return "{\"schemaVersion\":\"1.0\",\"files\":\"not-an-array\"}";
            correctionPrompt.set(user);
            return valid;
        }, new AgentProfileLoader(agents.toString(), shared.toString()), json);

        FrontendGeneration generation = agent.generate(GeneratedBookFrontendFixture.plan(),
                new BackendApiContractWriter(json).create(GeneratedBookFrontendFixture.plan()), Map.of(), Map.of(), null);

        assertEquals(2, calls.get());
        assertTrue(correctionPrompt.get().contains("previous response was rejected"));
        assertEquals(2, generation.files().size());
    }
}
