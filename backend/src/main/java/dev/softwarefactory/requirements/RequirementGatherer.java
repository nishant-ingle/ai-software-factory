package dev.softwarefactory.requirements;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.util.*;

@Service
public class RequirementGatherer {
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
        String system = "You are a careful product requirements interviewer. Have a detailed, friendly, bidirectional conversation. Ask one or two focused questions per turn to resolve material gaps. Do not design implementation. Distinguish user-stated facts from assumptions and open questions. Update the full structured draft without losing prior answers. Never mark requirements confirmed. Return only JSON with keys reply (string) and draft (object). Draft schema: appName, purpose, users (string array), entities ([{name,fields:[{name,type}]}]), features (string array), screens (string array), authentication (string), constraints (string array), assumptions (string array), openQuestions (string array). Preserve unanswered questions; an explicit 'I don't know' may remain an assumption but should not block submission unless truly essential.\nCurrent draft: " + write(draft);
        List<Map<String,String>> messages = new ArrayList<>(); messages.add(Map.of("role","system","content",system));
        for (Map<String,Object> item:history) messages.add(Map.of("role",String.valueOf(item.get("role")),"content",String.valueOf(item.get("content"))));
        if (history.isEmpty() && initialPrompt != null) messages.add(Map.of("role","user","content",initialPrompt));
        else messages.add(Map.of("role","user","content",userMessage));
        try {
            String content;
            if (provider.equals("openai")) {
                Map<String,Object> body=Map.of("model",model,"messages",messages,"response_format",Map.of("type","json_object"));
                String raw=http.post().uri(openAiBase+"/chat/completions").contentType(MediaType.APPLICATION_JSON)
                        .headers(h->{if(!openAiKey.isBlank())h.setBearerAuth(openAiKey);}).body(body).retrieve().body(String.class);
                content=json.readTree(raw).at("/choices/0/message/content").asText();
            } else {
                Map<String,Object> body=Map.of("model",model,"messages",messages,"stream",false,"format","json");
                String raw=http.post().uri(ollamaBase+"/api/chat").contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class);
                content=json.readTree(raw).at("/message/content").asText();
            }
            JsonNode result=json.readTree(content); String reply=result.path("reply").asText();
            if(reply.isBlank()||!isCompleteDraft(result.get("draft")))throw new IllegalStateException("Requirement-gatherer returned an incomplete response.");
            return new Turn(reply,json.treeToValue(result.get("draft"),RequirementDraft.class));
        } catch (Exception e) { throw new GathererUnavailableException("Requirement-gatherer could not produce a valid response. Your message was not saved; retry in a moment.",e); }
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
                if (!field.isObject() || !field.path("name").isTextual() || !field.path("type").isTextual()) return false;
        }
        return true;
    }
    private String write(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
    public record Turn(String reply,RequirementDraft draft){}
    public static class GathererUnavailableException extends RuntimeException { public GathererUnavailableException(String message,Throwable cause){super(message,cause);} }
}
