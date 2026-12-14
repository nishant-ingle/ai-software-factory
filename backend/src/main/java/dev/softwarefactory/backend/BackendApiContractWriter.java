package dev.softwarefactory.backend;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Produces the stable OpenAPI 3.0 JSON artifact shared with the frontend agent. */
@Component
public class BackendApiContractWriter {
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{([^}/]+)}");
    private final ObjectMapper json;

    public BackendApiContractWriter(ObjectMapper json) {
        this.json = json;
    }

    public ObjectNode create(ImplementationPlan plan) {
        validatePlan(plan);
        ObjectNode contract = json.createObjectNode();
        contract.put("openapi", "3.0.3");
        ObjectNode info = contract.putObject("info");
        info.put("title", plan.appName() + " API");
        info.put("version", "1.0.0");
        info.put("description", "Generated from the confirmed implementation plan.");
        ArrayNode servers = contract.putArray("servers");
        servers.addObject().put("url", "/");

        ObjectNode paths = contract.putObject("paths");
        Set<String> signatures = new HashSet<>();
        for (int index = 0; index < plan.apiOperations().size(); index++) {
            ApiOperation operation = plan.apiOperations().get(index);
            String method = operation.method().toLowerCase(Locale.ROOT);
            String signature = method + " " + operation.path();
            if (!signatures.add(signature)) throw new IllegalArgumentException("The plan repeats API operation '" + signature + "'.");
            JsonNode existingPath = paths.get(operation.path());
            ObjectNode path = existingPath instanceof ObjectNode object ? object : paths.putObject(operation.path());
            ObjectNode definition = path.putObject(method);
            definition.put("operationId", operationId(operation, index));
            definition.put("summary", operation.operation());
            definition.put("description", operation.description());
            definition.putArray("tags").add(operation.entity());
            copyStrings(definition.putArray("x-source-requirement-ids"), operation.sourceRequirementIds());
            copyStrings(definition.putArray("x-acceptance-criterion-ids"), operation.acceptanceCriterionIds());
            addParameters(definition, operation.path());
            addRequestBody(definition, operation);
            addResponses(definition, operation);
        }

        ObjectNode schemas = contract.putObject("components").putObject("schemas");
        for (PlannedEntity entity : plan.entities()) {
            ObjectNode entitySchema = objectSchema(schemas, BackendNames.className(entity.name()));
            entitySchema.put("description", entity.description());
            ObjectNode inputSchema = objectSchema(schemas, BackendNames.className(entity.name()) + "Input");
            for (PlannedField field : entity.fields()) {
                String type = BackendNames.normalizeType(field.type());
                addField(entitySchema, field.name(), type, !field.optional());
                addField(inputSchema, field.name(), type, !field.optional());
            }
            ObjectNode id = entitySchema.withObject("properties").putObject("id");
            id.put("type", "integer");
            id.put("format", "int64");
            id.put("readOnly", true);
            entitySchema.withArray("required").add("id");
        }
        return contract;
    }

    public byte[] write(ImplementationPlan plan) {
        ObjectNode contract = create(plan);
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsBytes(contract);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("OpenAPI contract JSON encoding failed: " + error.getOriginalMessage(), error);
        }
    }

    private void validatePlan(ImplementationPlan plan) {
        if (plan == null || !"1.0".equals(plan.schemaVersion()) || plan.appName() == null
                || plan.entities() == null || plan.apiOperations() == null || plan.entities().isEmpty()) {
            throw new IllegalArgumentException("Backend generation requires a valid E2B plan schema version 1.0.");
        }
        for (PlannedEntity entity : plan.entities()) {
            BackendNames.className(entity.name());
            if (entity.fields() == null) throw new IllegalArgumentException("Plan fields are missing for entity '" + entity.name() + "'.");
            for (PlannedField field : entity.fields()) {
                BackendNames.fieldName(field.name());
                BackendNames.normalizeType(field.type());
            }
        }
        for (ApiOperation operation : plan.apiOperations()) {
            if (operation == null || !operation.path().startsWith("/api/") || operation.path().contains("..")) {
                throw new IllegalArgumentException("Plan contains an unsafe API path.");
            }
        }
    }

    private ObjectNode objectSchema(ObjectNode schemas, String name) {
        ObjectNode schema = schemas.putObject(name);
        schema.put("type", "object");
        schema.putObject("properties");
        schema.putArray("required");
        return schema;
    }

    private void addField(ObjectNode schema, String fieldName, String normalizedType, boolean required) {
        ObjectNode property = schema.withObject("properties").putObject(fieldName);
        property.put("type", BackendNames.openApiType(normalizedType));
        String format = BackendNames.openApiFormat(normalizedType);
        if (!format.isEmpty()) property.put("format", format);
        if (required) schema.withArray("required").add(fieldName);
    }

    private void addParameters(ObjectNode definition, String path) {
        Matcher matcher = PATH_VARIABLE.matcher(path);
        ArrayNode parameters = definition.putArray("parameters");
        while (matcher.find()) {
            ObjectNode parameter = parameters.addObject();
            parameter.put("name", matcher.group(1));
            parameter.put("in", "path");
            parameter.put("required", true);
            parameter.putObject("schema").put("type", "integer").put("format", "int64");
        }
        if (parameters.isEmpty()) definition.remove("parameters");
    }

    private void addRequestBody(ObjectNode definition, ApiOperation operation) {
        if (!Set.of("POST", "PUT", "PATCH").contains(operation.method().toUpperCase(Locale.ROOT))) return;
        ObjectNode content = definition.putObject("requestBody").putObject("content");
        content.putObject("application/json").putObject("schema")
                .put("$ref", "#/components/schemas/" + BackendNames.className(operation.entity()) + "Input");
        definition.with("requestBody").put("required", true);
    }

    private void addResponses(ObjectNode definition, ApiOperation operation) {
        ObjectNode responses = definition.putObject("responses");
        String method = operation.method().toUpperCase(Locale.ROOT);
        String status = method.equals("POST") ? "201" : method.equals("DELETE") ? "204" : "200";
        ObjectNode response = responses.putObject(status);
        response.put("description", method.equals("DELETE") ? "The resource was deleted." : operation.description());
        if (method.equals("DELETE")) return;
        ObjectNode schema = response.putObject("content").putObject("application/json").putObject("schema");
        String entityRef = "#/components/schemas/" + BackendNames.className(operation.entity());
        if (method.equals("GET") && !PATH_VARIABLE.matcher(operation.path()).find()) {
            schema.put("type", "array");
            schema.putObject("items").put("$ref", entityRef);
        } else {
            schema.put("$ref", entityRef);
        }
    }

    private String operationId(ApiOperation operation, int index) {
        String value = BackendNames.fieldName(operation.entity() + " " + operation.operation());
        return value + "Op" + (index + 1);
    }

    private void copyStrings(ArrayNode output, java.util.List<String> values) {
        for (String value : values) output.add(value);
    }
}
