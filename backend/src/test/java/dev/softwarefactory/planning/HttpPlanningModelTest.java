package dev.softwarefactory.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpPlanningModelTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void callsOllamaWithJsonModeAndConfiguredModel() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://ollama.test/api/chat"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("llama3.2:3B")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"format\":\"json\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"num_predict\":16000")))
                .andRespond(withSuccess(json.writeValueAsString(Map.of("message", Map.of("content", "{\"schemaVersion\":\"1.0\"}"))),
                        MediaType.APPLICATION_JSON));
        HttpPlanningModel model = model(builder, "ollama", "llama3.2:3B", "https://openai.test/v1", "", "http://ollama.test");

        assertEquals("{\"schemaVersion\":\"1.0\"}", model.complete("role rules", "confirmed snapshot"));
        server.verify();
    }

    @Test
    void callsOpenAiCompatibleEndpointWithBearerCredentialAndJsonOutputMode() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String response = json.writeValueAsString(Map.of("choices", new Object[]{
                Map.of("message", Map.of("content", "{\"schemaVersion\":\"1.0\"}"))}));
        server.expect(requestTo("https://openai.test/v1/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer planner-test-key"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("o4-mini")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("json_object")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"max_completion_tokens\":16000")))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        HttpPlanningModel model = model(builder, "openai", "o4-mini", "https://openai.test/v1", "planner-test-key", "http://ollama.test");

        assertEquals("{\"schemaVersion\":\"1.0\"}", model.complete("role rules", "confirmed snapshot"));
        server.verify();
    }

    @Test
    void classifiesProviderServerErrorsAsRetryable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://ollama.test/api/chat")).andRespond(withServerError());
        HttpPlanningModel model = model(builder, "ollama", "test-model", "https://openai.test/v1", "", "http://ollama.test");

        PlanningException error = assertThrows(PlanningException.class,
                () -> model.complete("role rules", "confirmed snapshot"));

        assertTrue(error.retryable());
        assertTrue(error.getMessage().contains("HTTP 500"));
        server.verify();
    }

    @Test
    void rejectsUnknownProviderAndMalformedResponseEnvelopeWithoutRetrying() {
        HttpPlanningModel unknown = model(RestClient.builder(), "unknown", "test-model", "https://openai.test/v1", "", "http://ollama.test");
        PlanningException providerError = assertThrows(PlanningException.class,
                () -> unknown.complete("role rules", "confirmed snapshot"));
        assertFalse(providerError.retryable());

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://ollama.test/api/chat"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        PlanningException envelopeError = assertThrows(PlanningException.class,
                () -> model(builder, "ollama", "test-model", "https://openai.test/v1", "", "http://ollama.test")
                        .complete("role rules", "confirmed snapshot"));
        assertFalse(envelopeError.retryable());
        server.verify();
    }

    private HttpPlanningModel model(RestClient.Builder builder, String provider, String model, String openAiBase,
            String openAiKey, String ollamaBase) {
        return new HttpPlanningModel(builder, json, provider, model, openAiBase, openAiKey, ollamaBase);
    }
}
