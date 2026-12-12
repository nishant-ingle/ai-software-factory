package dev.softwarefactory.requirements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class RequirementGathererTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void sendsCurrentDraftAndConversationToOllamaAndParsesTheTurn() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        RequirementDraft draft = new RequirementDraft("Book reader", "Read and organize books", List.of(), List.of(),
                List.of(), List.of(), "None", List.of(), List.of(), List.of());
        String content = json.writeValueAsString(Map.of("reply", "Who will use the app?", "draft", completeDraft()));
        String response = json.writeValueAsString(Map.of("message", Map.of("content", content)));
        server.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Current draft")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Read and organize books")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Add search")))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        RequirementGatherer gatherer = new RequirementGatherer(builder, json, "ollama", "llama3.2:3b",
                "https://api.openai.com/v1", "", "http://ollama.test");
        RequirementGatherer.Turn turn = gatherer.respond(null, draft,
                List.of(Map.of("role", "user", "content", "Book reader")), "Add search");

        assertEquals("Who will use the app?", turn.reply());
        assertEquals("Track books", turn.draft().purpose());
        server.verify();
    }

    @Test
    void rejectsMalformedModelDraftWithoutReturningItAsAValidTurn() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String content = "{\"reply\":\"Tell me more\",\"draft\":{\"purpose\":\"Track books\"}}";
        server.expect(requestTo("http://ollama.test/api/chat"))
                .andRespond(withSuccess(json.writeValueAsString(Map.of("message", Map.of("content", content))), MediaType.APPLICATION_JSON));
        RequirementGatherer gatherer = new RequirementGatherer(builder, json, "ollama", "llama3.2:3b",
                "https://api.openai.com/v1", "", "http://ollama.test");

        assertThrows(RequirementGatherer.GathererUnavailableException.class,
                () -> gatherer.respond("Book tracker", RequirementDraft.empty(), List.of(), null));
        server.verify();
    }

    @Test
    void routesOpenAiProviderWithConfiguredModelAndKey() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String content = json.writeValueAsString(Map.of("reply", "What kind of reader?", "draft", completeDraft()));
        String response = json.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", content)))));
        server.expect(requestTo("https://openai.test/v1/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("o4-mini")))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        RequirementGatherer gatherer = new RequirementGatherer(builder, json, "openai", "o4-mini",
                "https://openai.test/v1", "test-key", "http://ollama.test");

        RequirementGatherer.Turn turn = gatherer.respond("Book tracker", RequirementDraft.empty(), List.of(), null);

        assertEquals("What kind of reader?", turn.reply());
        server.verify();
    }

    private Map<String, Object> completeDraft() {
        return Map.of("appName", "Book reader", "purpose", "Track books", "users", List.of("Reader"),
                "entities", List.of(Map.of("name", "Book", "fields", List.of(Map.of("name", "title", "type", "string")))),
                "features", List.of("Add books"), "screens", List.of("Library"), "authentication", "None",
                "constraints", List.of(), "assumptions", List.of(), "openQuestions", List.of());
    }
}
