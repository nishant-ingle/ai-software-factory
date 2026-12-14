package dev.softwarefactory.backend;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.agents.AgentModel;
import dev.softwarefactory.agents.AgentProfileLoader;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.PlanningException;
import dev.softwarefactory.runs.RunContracts.StageResult;
import java.io.IOException;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Backend implementation agent with an explicit role profile and a machine-validated file response. */
@Service
public class BackendAgent {
    private final AgentModel model;
    private final AgentProfileLoader profiles;
    private final ObjectMapper json;

    public BackendAgent(AgentModel model, AgentProfileLoader profiles, ObjectMapper json) {
        this.model = model;
        this.profiles = profiles;
        this.json = json;
    }

    public BackendGeneration generate(ImplementationPlan plan, JsonNode apiContract,
            Map<String, String> backendTests, Map<String, String> existingGeneratedFiles, StageResult repairContext) {
        if (plan == null || !"1.0".equals(plan.schemaVersion()) || apiContract == null || backendTests == null) {
            throw new BackendAgentException("Backend generation requires the validated E2B plan, API contract, and E3A backend tests.", false);
        }
        String system;
        String user;
        try {
            system = systemPrompt(profiles.load("backend"));
            user = userPrompt(plan, apiContract, backendTests, existingGeneratedFiles, repairContext);
        } catch (PlanningException error) {
            throw new BackendAgentException(error.getMessage(), error.retryable(), error);
        } catch (BackendAgentException error) {
            throw error;
        } catch (Exception error) {
            throw new BackendAgentException("Backend agent could not prepare the implementation request.", false, error);
        }

        for (int formatAttempt = 0; formatAttempt < 2; formatAttempt++) {
            String response;
            try {
                response = model.complete(system, user);
            } catch (PlanningException error) {
                throw new BackendAgentException(error.getMessage(), error.retryable(), error);
            } catch (BackendAgentException error) {
                throw error;
            } catch (Exception error) {
                throw new BackendAgentException("Backend agent could not prepare the implementation request.", false, error);
            }

            try {
                JsonNode root = json.readTree(response);
                if (root == null || !root.isObject() || !root.has("schemaVersion") || !root.get("schemaVersion").isTextual()
                        || !root.has("files") || !root.get("files").isArray()) {
                    throw new BackendAgentException("Backend agent response must contain schemaVersion and a files array.", false);
                }
                BackendGeneration generation = json.readerFor(BackendGeneration.class)
                        .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(root);
                if (!"1.0".equals(generation.schemaVersion())) {
                    throw new BackendAgentException("Backend agent returned an unsupported response schema.", false);
                }
                return generation;
            } catch (BackendAgentException error) {
                if (formatAttempt == 1) throw error;
                system += "\nCorrection pass: the previous response did not match the required backend response schema. "
                        + error.getMessage() + " Return only a valid JSON object with schemaVersion='1.0' and a files array. "
                        + "Do not include markdown, comments, unknown fields, or authored test files.";
            } catch (IOException error) {
                if (formatAttempt == 1) {
                    throw new BackendAgentException("Backend agent returned malformed JSON or unknown fields.", false, error);
                }
                system += "\nCorrection pass: the previous response was malformed JSON or contained unknown fields. "
                        + "Return exactly one valid JSON object matching the required schemaVersion='1.0' and files array. "
                        + "Do not include markdown, commentary, unknown fields, or authored test files.";
            }
            user += "\nYour prior response failed backend JSON/schema validation. Correct its format and return the complete production source response only.";
        }
        throw new BackendAgentException("Backend agent could not return a valid response after one format correction.", false);
    }

    private String systemPrompt(String profile) {
        return profile + "\n\nBackend implementation protocol:\n"
                + "- Treat the validated plan and OpenAPI contract as the only source of truth. Implement every listed API operation at the exact HTTP method and path. Do not invent endpoints, entities, fields, or behaviors.\n"
                + "- Generate Java 21 Spring Boot production source. The factory writes the Flyway migration deterministically from the plan, so do not return SQL migration files. Use JdbcTemplate, constructor injection, prepared parameters, and the H2 schema configured by the template. Do not add or change dependencies.\n"
                + "- For each entity, generate only <Entity>Service.java and <Entity>Controller.java under backend/src/main/java/generated/app/<entity-package>/. The factory supplies <Entity>.java, <Entity>Request.java, <Entity>NotFoundException.java (construct with the missing record id), a concrete JdbcTemplate <Entity>Repository.java, ApiExceptionHandler.java, and the Flyway migration. Do not generate or replace those factory-owned files.\n"
                + "- Entity package names, class names, Java field names, SQL table/column names, and Java/SQL field types are supplied in the implementation context; use them exactly. Reserved SQL column names are suffixed with _value in that mapping. The factory model and request DTO preserve original JSON field names, types, and optionality. Use tables app_<snake_entity>, an identity BIGINT id column, and the supplied column names.\n"
                + "- Put each full absolute API path directly on the matching @GetMapping, @PostMapping, @PutMapping, @PatchMapping, or @DeleteMapping annotation. Do not split route paths between class and method annotations. Use @Valid on every mutation request body. Put a Jakarta validation constraint on every request field.\n"
                + "- Implement create, list/read, update, and delete according to the operations present in the plan. Return a clear 404 for missing IDs, 201 for creates, 204 for deletes, and consistent validation errors from @RestControllerAdvice handling MethodArgumentNotValidException. Never interpolate user input into SQL.\n"
                + "- Do not modify tests, frontend files, the POM, or the template's GeneratedApplication/HealthController. Do not include secrets.\n"
                + "- Return exactly one JSON object with schemaVersion='1.0' and files:[{path:string,contents:string}]. Include only changed service/controller production files. No markdown fences or commentary.";
    }

    private String userPrompt(ImplementationPlan plan, JsonNode apiContract, Map<String, String> backendTests,
            Map<String, String> existingGeneratedFiles, StageResult repairContext) {
        try {
            var input = json.createObjectNode();
            input.put("schemaVersion", "1.0");
            input.set("implementationPlan", json.valueToTree(plan));
            input.set("openApiContract", apiContract);
            input.set("javaConventions", json.valueToTree(plan.entities().stream().map(entity -> json.createObjectNode()
                    .put("entity", entity.name())
                    .put("entityClass", BackendNames.className(entity.name()))
                    .put("entityPackage", BackendNames.packageName(entity.name()))
                    .put("table", BackendNames.tableName(entity.name()))
                    .set("fields", json.valueToTree(entity.fields().stream().map(field -> json.createObjectNode()
                            .put("name", field.name()).put("javaName", BackendNames.fieldName(field.name()))
                            .put("javaType", BackendNames.javaType(field.type())).put("sqlType", BackendNames.sqlType(field.type()))
                            .put("optional", field.optional())
                            .put("column", BackendNames.columnName(field.name()))).toList()))).toList()));
            input.set("prewrittenBackendTests", json.valueToTree(backendTests));
            input.set("existingGeneratedBackendFiles", json.valueToTree(existingGeneratedFiles == null ? Map.of() : existingGeneratedFiles));
            if (repairContext != null) {
                var repair = input.putObject("repairContext");
                repair.put("summary", repairContext.summary());
                repair.put("failedCriterion", repairContext.failedCriterion());
            }
            return json.writerWithDefaultPrettyPrinter().writeValueAsString(input);
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw new BackendAgentException("Validated backend inputs could not be encoded for the agent.", false, error);
        }
    }
}
