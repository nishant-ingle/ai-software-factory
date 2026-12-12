package dev.softwarefactory.requirements;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.web.client.RestClient;

class RequirementSessionPersistenceTest {
    @TempDir Path temporaryDirectory;

    @Test
    void conversationAndDraftSurviveServiceAndDatabaseRestart() throws Exception {
        String databaseUrl = "jdbc:h2:file:" + temporaryDirectory.resolve("requirements").toAbsolutePath();
        RequirementDraft expectedDraft = new RequirementDraft("Book reader", "Track books", List.of("Reader"), List.of(),
                List.of("Add books"), List.of("Library"), "None", List.of(), List.of(), List.of());
        ObjectMapper json = new ObjectMapper();

        HikariDataSource initialDatabase = database(databaseUrl);
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(initialDatabase);
        RequirementsController initialService = new RequirementsController(new JdbcTemplate(initialDatabase), json,
                stubGatherer(expectedDraft), new RequirementWriteService(new JdbcTemplate(initialDatabase), json));
        Map<?, ?> created = (Map<?, ?>) initialService.start(new RequirementsController.StartRequest("A book reader")).get("session");
        UUID sessionId = UUID.fromString((String) created.get("id"));
        initialDatabase.close();

        HikariDataSource reopenedDatabase = database(databaseUrl);
        try {
            RequirementsController restartedService = new RequirementsController(new JdbcTemplate(reopenedDatabase), json,
                    stubGatherer(expectedDraft), new RequirementWriteService(new JdbcTemplate(reopenedDatabase), json));
            Map<String, Object> recovered = restartedService.get(sessionId);
            Map<?, ?> session = (Map<?, ?>) recovered.get("session");
            assertEquals("DRAFT", session.get("status"));
            assertEquals("Track books", ((RequirementDraft) session.get("draft")).purpose());
            assertEquals(2, ((List<?>) recovered.get("messages")).size());
        } finally {
            reopenedDatabase.close();
        }
    }

    private HikariDataSource database(String url) {
        HikariDataSource database = new HikariDataSource();
        database.setJdbcUrl(url);
        database.setUsername("sa");
        database.setPassword("");
        return database;
    }

    private RequirementGatherer stubGatherer(RequirementDraft draft) {
        return new RequirementGatherer(RestClient.builder(), new ObjectMapper(), "ollama", "test",
                "http://localhost", "", "http://localhost") {
            @Override
            public Turn respond(String initial, RequirementDraft prior, List<Map<String, Object>> history, String message) {
                return new Turn("Who will use the app?", draft);
            }
        };
    }
}
