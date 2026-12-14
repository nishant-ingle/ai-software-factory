package dev.softwarefactory.requirements;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.ProviderErrorMessages;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import java.util.*;

@Service
public class RequirementGatherer {
    private static final int MAX_OUTPUT_TOKENS = 6_000;
    private static final int MAX_CORRECTION_ATTEMPTS = 1;
    private final RestClient http;
    private final ObjectMapper json;
    private final String provider, model, openAiKey;
    private final String openAiBase, ollamaBase;

    public RequirementGatherer(RestClient.Builder builder, ObjectMapper json,
            @Value("${factory.llm.provider:ollama}") String provider,
            @Value("${factory.llm.model:llama3.2:3b}") String model,
            @Value("${factory.llm.openai-base:https://api.openai.com/v1}") String openAiBase,
            @Value("${factory.llm.openai-key:}") String openAiKey,
            @Value("${factory.llm.ollama-base:http://localhost:11434}") String ollamaBase) {
        this.http=builder.build(); this.json=json; this.provider=provider.toLowerCase(Locale.ROOT);
        this.model=model; this.openAiBase=openAiBase; this.openAiKey=openAiKey; this.ollamaBase=ollamaBase;
    }

    public Turn respond(String initialPrompt, RequirementDraft draft, List<Map<String,Object>> history, String userMessage) {
        String system = "You are a careful product requirements interviewer. Have a detailed, friendly, bidirectional conversation. Ask at most two focused questions per turn, only to resolve material gaps. Do not make optional preferences blockers; record a sensible simple default as an assumption when the user has not specified it. Do not design implementation. Distinguish user-stated facts from assumptions and open questions. Update the full structured draft without losing prior answers. The openQuestions array must contain only the current unanswered questions; remove questions answered by the user's latest message. Never mark requirements confirmed. Return only JSON with keys reply (string) and draft (object). Draft schema: appName, purpose, users (string array), entities ([{name,fields:[{name,type,optional}]}]), features (string array), screens (string array), authentication (string), constraints (string array), assumptions (string array), openQuestions (string array). Preserve a field explicitly described as optional with optional=true; otherwise use optional=false. Users do not provide an entity/field input. For every supported CRUD app, always infer a concise entity and its minimal directly supported fields from the user's purpose, described data, features, and screens, even when they do not name a record type or schema. Preserve any entity or field details they state in natural language. Explain inferred data model choices in the reply for review; ask a focused question only when ambiguity materially changes what data the app stores. Do not infer unrelated data or optional product features. Preserve unanswered questions; an explicit 'I don't know' may remain an assumption but should not block submission unless truly essential.\nCurrent draft: " + write(draft);
        List<Map<String,String>> messages = new ArrayList<>(); messages.add(Map.of("role","system","content",system));
        for (Map<String,Object> item:history) messages.add(Map.of("role",String.valueOf(item.get("role")),"content",String.valueOf(item.get("content"))));
        if (history.isEmpty() && initialPrompt != null) messages.add(Map.of("role","user","content",initialPrompt));
        else messages.add(Map.of("role","user","content",userMessage));
        try {
            String content = complete(messages);
            try {
                return parseTurn(content);
            } catch (InvalidModelResponseException firstFailure) {
                for (int attempt = 0; attempt < MAX_CORRECTION_ATTEMPTS; attempt++) {
                    List<Map<String, String>> repairMessages = new ArrayList<>(messages);
                    repairMessages.add(Map.of("role", "assistant", "content", content));
                    repairMessages.add(Map.of("role", "user", "content",
                            "Your previous response was invalid: " + firstFailure.getMessage()
                                    + " Return a complete corrected JSON object with both reply and every draft field, including optional:boolean on every entity field. "
                                    + "Preserve the current requirements and the user's latest message. Use empty arrays for lists with no values."));
                    content = complete(repairMessages);
                    try {
                        return parseTurn(content);
                    } catch (InvalidModelResponseException correctedFailure) {
                        throw new GathererUnavailableException(
                                "The configured model returned an incomplete requirements response after one correction attempt. "
                                        + "Your message was not saved; retry or choose a model that supports JSON output.", correctedFailure);
                    }
                }
                throw new IllegalStateException("No requirements correction attempt was made.", firstFailure);
            }
        } catch (GathererUnavailableException error) {
            throw error;
        } catch (RestClientException error) {
            throw new GathererUnavailableException(ProviderErrorMessages.describe(provider, model, error)
                    + " Your message was not saved.", error);
        } catch (Exception error) {
            throw new GathererUnavailableException("Could not prepare the requirements request. Your message was not saved; check the conversation and retry.", error);
        }
    }

    private String complete(List<Map<String, String>> messages) {
        if (provider.equals("openai")) {
            Map<String,Object> body=Map.of("model",model,"messages",messages,
                    "max_completion_tokens",MAX_OUTPUT_TOKENS,"response_format",openAiResponseFormat());
            String raw=http.post().uri(openAiBase+"/chat/completions").contentType(MediaType.APPLICATION_JSON)
                    .headers(h->{if(!openAiKey.isBlank())h.setBearerAuth(openAiKey);}).body(body).retrieve().body(String.class);
            return content(raw, "/choices/0/message/content");
        }
        if (provider.equals("ollama")) {
            Map<String,Object> body=Map.of("model",model,"messages",messages,"stream",false,"format","json",
                    "options",Map.of("num_predict",MAX_OUTPUT_TOKENS));
            String raw=http.post().uri(ollamaBase+"/api/chat").contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class);
            return content(raw, "/message/content");
        }
        throw new GathererUnavailableException("Unsupported LLM provider '" + provider + "'. Configure 'ollama' or 'openai'.", null);
    }

    private Map<String, Object> openAiResponseFormat() {
        Map<String, Object> field = Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of(
                        "name", Map.of("type", "string"),
                        "type", Map.of("type", "string"),
                        "optional", Map.of("type", "boolean")),
                "required", List.of("name", "type", "optional"));
        Map<String, Object> entity = Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of(
                        "name", Map.of("type", "string"),
                        "fields", Map.of("type", "array", "items", field)),
                "required", List.of("name", "fields"));
        Map<String, Object> draft = Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of(
                        "appName", Map.of("type", "string"),
                        "purpose", Map.of("type", "string"),
                        "users", Map.of("type", "array", "items", Map.of("type", "string")),
                        "entities", Map.of("type", "array", "items", entity),
                        "features", Map.of("type", "array", "items", Map.of("type", "string")),
                        "screens", Map.of("type", "array", "items", Map.of("type", "string")),
                        "authentication", Map.of("type", "string"),
                        "constraints", Map.of("type", "array", "items", Map.of("type", "string")),
                        "assumptions", Map.of("type", "array", "items", Map.of("type", "string")),
                        "openQuestions", Map.of("type", "array", "items", Map.of("type", "string"))),
                "required", List.of("appName", "purpose", "users", "entities", "features", "screens",
                        "authentication", "constraints", "assumptions", "openQuestions"));
        Map<String, Object> turn = Map.of(
                "type", "object",
                "additionalProperties", false,
                "properties", Map.of("reply", Map.of("type", "string"), "draft", draft),
                "required", List.of("reply", "draft"));
        return Map.of("type", "json_schema", "json_schema", Map.of(
                "name", "requirements_turn", "strict", true, "schema", turn));
    }

    private String content(String raw, String pointer) {
        try {
            JsonNode result=json.readTree(raw).at(pointer);
            if (!result.isTextual() || result.asText().isBlank())
                throw new GathererUnavailableException("The configured model returned no requirements response content. Your message was not saved; retry.", null);
            return result.asText();
        } catch (GathererUnavailableException error) {
            throw error;
        } catch (Exception error) {
            throw new GathererUnavailableException("The configured model returned an invalid response envelope. Your message was not saved; retry.", error);
        }
    }

    private Turn parseTurn(String content) {
        JsonNode result;
        try {
            result=json.readTree(content);
        } catch (Exception error) {
            throw new InvalidModelResponseException("The response was not valid JSON.", error);
        }
        String reply=result == null ? "" : result.path("reply").asText();
        if(reply.isBlank()||result == null||!isCompleteDraft(result.get("draft")))
            throw new InvalidModelResponseException("The response omitted a required reply or draft field.", null);
        try {
            RequirementDraft draft = json.treeToValue(result.get("draft"),RequirementDraft.class);
            List<String> questions = draft.openQuestions().stream().filter(question -> !isGenericInvitation(question))
                    .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            if (questions.isEmpty()) questions.addAll(extractQuestions(reply));
            if (questions.size() > 2) questions = new ArrayList<>(questions.subList(0, 2));
            boolean missingName = draft.appName().isBlank();
            boolean missingPurpose = draft.purpose().isBlank();
            String requiredQuestion = missingName && missingPurpose
                    ? "What would you like to name the app, and what should it help its users do?"
                    : missingName ? "What would you like to name the app?"
                    : missingPurpose ? "What should the app help its users do?" : null;
            if (requiredQuestion != null && !containsQuestionAbout(questions, missingName && missingPurpose ? "name-and-purpose" : missingName ? "name" : "purpose")) {
                if (questions.size() == 2) questions.remove(1);
                questions.add(requiredQuestion);
            }
            if (missingName || missingPurpose) {
                StringBuilder followUp = new StringBuilder("Before I prepare the requirements summary, ");
                if (missingName && missingPurpose) followUp.append("what would you like to name the app, and what should it help its users do?");
                else if (missingName) followUp.append("what would you like to name the app?");
                else followUp.append("what should the app help its users do?");
                if (!reply.endsWith("?") && !reply.endsWith(".")) reply += ".";
                reply += "\n\n" + followUp;
            }
            if (!questions.equals(draft.openQuestions())) draft = withOpenQuestions(draft, questions);
            return new Turn(reply, draft);
        } catch (Exception error) {
            throw new InvalidModelResponseException("The draft did not match the requirements schema.", error);
        }
    }
    private boolean isCompleteDraft(JsonNode draft) {
        if (draft == null || !draft.isObject()) return false;
        for (String field : List.of("appName", "purpose", "authentication"))
            if (!draft.has(field) || !draft.get(field).isTextual()) return false;
        for (String field : List.of("users", "features", "screens", "constraints", "assumptions", "openQuestions")) {
            JsonNode values = draft.get(field);
            if (values == null || !values.isArray()) return false;
            for (JsonNode value : values) if (!value.isTextual()) return false;
        }
        JsonNode entities = draft.get("entities");
        if (entities == null || !entities.isArray()) return false;
        for (JsonNode entity : entities) {
            if (!entity.isObject() || !entity.path("name").isTextual() || !entity.path("fields").isArray()) return false;
            for (JsonNode field : entity.path("fields"))
                if (!field.isObject() || !field.path("name").isTextual() || !field.path("type").isTextual()
                        || !field.path("optional").isBoolean()) return false;
        }
        return true;
    }

    private List<String> extractQuestions(String reply) {
        List<String> questions = new ArrayList<>();
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?:^|[.!?]\\s*)([^.!?]*\\?)").matcher(reply);
        while (matcher.find()) {
            String question = matcher.group(1).trim().replaceFirst("^\\d+[.)]\\s*", "");
            if (!question.isBlank() && !isGenericInvitation(question)) questions.add(question);
        }
        return questions;
    }

    private boolean isGenericInvitation(String question) {
        String normalized = question.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        return normalized.contains("anything else")
                && (normalized.contains("revise") || normalized.contains("add") || normalized.contains("change"))
                || normalized.startsWith("any other requirement")
                || normalized.startsWith("any other change");
    }

    private void addQuestion(List<String> questions, String candidate) {
        String normalized = candidate.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", "").trim();
        boolean alreadyAsked = questions.stream().map(question -> question.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9 ]", "").trim()).anyMatch(existing -> existing.equals(normalized));
        if (!alreadyAsked) questions.add(candidate);
    }

    private boolean containsQuestionAbout(List<String> questions, String subject) {
        return questions.stream().map(question -> question.toLowerCase(Locale.ROOT)).anyMatch(question -> {
            if (subject.equals("name-and-purpose")) return (question.contains("name") || question.contains("called"))
                    && (question.contains("purpose") || question.contains("help") || question.contains("goal"));
            if (subject.equals("name")) return question.contains("name") || question.contains("called");
            return question.contains("purpose") || question.contains("help") || question.contains("goal");
        });
    }

    private RequirementDraft withOpenQuestions(RequirementDraft draft, List<String> questions) {
        return new RequirementDraft(draft.appName(), draft.purpose(), draft.users(), draft.entities(), draft.features(),
                draft.screens(), draft.authentication(), draft.constraints(), draft.assumptions(), questions);
    }
    private String write(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    public record Turn(String reply,RequirementDraft draft){}
    public static class GathererUnavailableException extends RuntimeException { public GathererUnavailableException(String message,Throwable cause){super(message,cause);} }
    private static class InvalidModelResponseException extends RuntimeException {
        InvalidModelResponseException(String message, Throwable cause) { super(message, cause); }
    }
}
