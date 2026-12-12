package dev.softwarefactory.planning;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Provider adapter for the same local Ollama and OpenAI-compatible endpoints used by E1. */
@Component
public class HttpPlanningModel implements PlanningModel {
    private static final int MAX_OUTPUT_TOKENS = 6_000;

    private final RestClient http;
    private final ObjectMapper json;
    private final String provider;
    private final String model;
    private final String openAiBase;
    private final String openAiKey;
    private final String ollamaBase;

    public HttpPlanningModel(RestClient.Builder builder, ObjectMapper json,
            @Value("${factory.planner.provider:${factory.llm.provider:ollama}}") String provider,
            @Value("${factory.planner.model:${factory.llm.model:llama3.2:3b}}") String model,
            @Value("${factory.llm.openai-base:https://api.openai.com/v1}") String openAiBase,
            @Value("${factory.llm.openai-key:}") String openAiKey,
            @Value("${factory.llm.ollama-base:http://localhost:11434}") String ollamaBase) {
        this.http = builder.build();
        this.json = json;
        this.provider = provider.toLowerCase(Locale.ROOT);
        this.model = model;
        this.openAiBase = trimSlash(openAiBase);
        this.openAiKey = openAiKey;
        this.ollamaBase = trimSlash(ollamaBase);
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        List<Map<String, String>> messages = List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt));
        try {
            String raw;
            if (provider.equals("openai")) {
                Map<String, Object> body = Map.of(
                        "model", model,
                        "messages", messages,
                        "max_completion_tokens", MAX_OUTPUT_TOKENS,
                        "response_format", Map.of("type", "json_object"));
                raw = http.post().uri(openAiBase + "/chat/completions").contentType(MediaType.APPLICATION_JSON)
                        .headers(headers -> { if (!openAiKey.isBlank()) headers.setBearerAuth(openAiKey); })
                        .body(body).retrieve().body(String.class);
                return content(raw, "/choices/0/message/content");
            }
            if (provider.equals("ollama")) {
                Map<String, Object> body = Map.of(
                        "model", model,
                        "messages", messages,
                        "stream", false,
                        "format", "json",
                        "options", Map.of("num_predict", MAX_OUTPUT_TOKENS));
                raw = http.post().uri(ollamaBase + "/api/chat").contentType(MediaType.APPLICATION_JSON)
                        .body(body).retrieve().body(String.class);
                return content(raw, "/message/content");
            }
            throw new PlanningException("Unsupported planner provider. Configure 'ollama' or 'openai'.", false);
        } catch (PlanningException error) {
            throw error;
        } catch (HttpStatusCodeException error) {
            HttpStatusCode status = error.getStatusCode();
            boolean retryable = status.is5xxServerError() || status.value() == 429;
            throw new PlanningException("Planner provider returned HTTP " + status.value()
                    + (retryable ? "; the request can be retried." : "; verify the provider, model, and credentials."),
                    retryable, error);
        } catch (ResourceAccessException error) {
            throw new PlanningException("Planner provider could not be reached; check that it is running and reachable.", true, error);
        } catch (RestClientException error) {
            throw new PlanningException("Planner provider request failed before a valid plan response was received.", true, error);
        }
    }

    private String content(String raw, String pointer) {
        try {
            JsonNode root = json.readTree(raw);
            JsonNode result = root.at(pointer);
            if (!result.isTextual() || result.asText().isBlank()) {
                throw new PlanningException("Planner provider returned no JSON plan content.", false);
            }
            return result.asText();
        } catch (PlanningException error) {
            throw error;
        } catch (Exception error) {
            throw new PlanningException("Planner provider returned an invalid response envelope.", false, error);
        }
    }

    private static String trimSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
