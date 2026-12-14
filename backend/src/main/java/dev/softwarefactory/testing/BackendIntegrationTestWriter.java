package dev.softwarefactory.testing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendNames;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import dev.softwarefactory.testing.TestAuthoringManifest.ApiCheck;
import dev.softwarefactory.testing.TestAuthoringManifest.AuthoredTest;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Produces executable Spring MVC integration tests directly from the validated CRUD contract. */
final class BackendIntegrationTestWriter {
    private final ObjectMapper json;

    BackendIntegrationTestWriter(ObjectMapper json) {
        this.json = json;
    }

    List<AuthoredTest> create(ImplementationPlan plan) throws JsonProcessingException {
        List<AuthoredTest> tests = new ArrayList<>();
        for (PlannedEntity entity : plan.entities()) {
            List<ApiOperation> operations = plan.apiOperations().stream()
                    .filter(operation -> operation.entity().equals(entity.name()))
                    .sorted(java.util.Comparator.comparingInt(this::order))
                    .toList();
            if (operations.isEmpty()) continue;
            String className = BackendNames.className(entity.name()) + "ContractIntegrationTest";
            String packageName = BackendNames.packageName(entity.name());
            String path = "backend/src/test/java/generated/app/" + packageName + "/" + className + ".java";
            String source = source(className, entity, operations);
            List<String> criteria = criteriaFor(plan, operations);
            List<ApiCheck> checks = operations.stream()
                    .map(operation -> new ApiCheck(operation.method(), operation.path())).toList();
            tests.add(new AuthoredTest(path, "BACKEND_INTEGRATION", criteria, List.of(), checks, "RED", source));
        }
        return List.copyOf(tests);
    }

    private List<String> criteriaFor(ImplementationPlan plan, List<ApiOperation> operations) {
        LinkedHashSet<String> criteria = new LinkedHashSet<>();
        operations.stream().flatMap(operation -> safe(operation.acceptanceCriterionIds()).stream()).forEach(criteria::add);
        Set<String> operationSources = operations.stream().flatMap(operation -> safe(operation.sourceRequirementIds()).stream())
                .collect(java.util.stream.Collectors.toSet());
        safe(plan.acceptanceCriteria()).stream()
                .filter(criterion -> safe(criterion.sourceRequirementIds()).stream().anyMatch(operationSources::contains))
                .map(ImplementationPlan.AcceptanceCriterion::id).forEach(criteria::add);
        return List.copyOf(criteria);
    }

    List<AuthoredTest> create(ImplementationPlan plan, List<AuthoredTest> modelTests) throws JsonProcessingException {
        List<AuthoredTest> generated = create(plan);
        List<AuthoredTest> completed = new ArrayList<>();
        for (AuthoredTest test : generated) {
            Set<String> coveredOperations = safe(test.apiChecks()).stream()
                    .map(check -> check.method().toUpperCase(java.util.Locale.ROOT) + " " + check.path())
                    .collect(java.util.stream.Collectors.toSet());
            List<String> linkedCriteria = new ArrayList<>(safe(test.criterionIds()));
            for (AuthoredTest modelTest : safe(modelTests)) {
                if (modelTest == null || !"BACKEND_INTEGRATION".equals(modelTest.kind())) continue;
                boolean coversEntityOperation = safe(modelTest.apiChecks()).stream().filter(java.util.Objects::nonNull)
                        .anyMatch(check -> coveredOperations.contains(check.method().toUpperCase(java.util.Locale.ROOT) + " " + check.path()));
                if (coversEntityOperation) {
                    for (String id : safe(modelTest.criterionIds())) if (!linkedCriteria.contains(id)) linkedCriteria.add(id);
                }
            }
            completed.add(new AuthoredTest(test.path(), test.kind(), linkedCriteria, test.pageNames(), test.apiChecks(),
                    test.expectedInitialStatus(), test.contents()));
        }
        return List.copyOf(completed);
    }

    private String source(String className, PlannedEntity entity, List<ApiOperation> operations)
            throws JsonProcessingException {
        Map<String, Object> initialValues = values(entity, false);
        Map<String, Object> updatedValues = values(entity, true);
        String initialJson = javaString(json.writeValueAsString(initialValues));
        String updatedJson = javaString(json.writeValueAsString(updatedValues));
        StringBuilder source = new StringBuilder("package generated.app.")
                .append(BackendNames.packageName(entity.name())).append(";\n\n")
                .append("import static org.junit.jupiter.api.Assertions.assertFalse;\n")
                .append("import static org.springframework.http.MediaType.APPLICATION_JSON;\n")
                .append("import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;\n")
                .append("import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;\n")
                .append("import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;\n\n")
                .append("import com.fasterxml.jackson.databind.JsonNode;\n")
                .append("import com.fasterxml.jackson.databind.ObjectMapper;\n")
                .append("import org.junit.jupiter.api.Test;\n")
                .append("import org.springframework.beans.factory.annotation.Autowired;\n")
                .append("import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;\n")
                .append("import org.springframework.boot.test.context.SpringBootTest;\n")
                .append("import org.springframework.http.HttpMethod;\n")
                .append("import org.springframework.test.web.servlet.MockMvc;\n")
                .append("import org.springframework.test.web.servlet.MvcResult;\n\n")
                .append("@SpringBootTest(classes = generated.app.GeneratedApplication.class)\n")
                .append("@AutoConfigureMockMvc\n")
                .append("class ").append(className).append(" {\n")
                .append("    @Autowired MockMvc mvc;\n")
                .append("    private final ObjectMapper json = new ObjectMapper();\n\n")
                .append("    @Test\n")
                .append("    void plannedApiOperationsWorkForARealRecord() throws Exception {\n")
                .append("        String id = \"1\";\n");

        int index = 0;
        for (ApiOperation operation : operations) {
            String method = operation.method().toUpperCase(java.util.Locale.ROOT);
            String pathExpression = pathExpression(operation.path());
            source.append("        MvcResult result").append(index).append(" = mvc.perform(request(HttpMethod.")
                    .append(method).append(", ").append(pathExpression).append(")");
            if (Set.of("POST", "PUT", "PATCH").contains(method)) {
                source.append("\n                .contentType(APPLICATION_JSON)\n                .content(")
                        .append("POST".equals(method) ? initialJson : updatedJson).append(")");
            }
            source.append(")\n                .andExpect(status().is(").append(statusCode(method)).append("))");
            if ("GET".equals(method) && pathHasParameter(operation.path()) && !entity.fields().isEmpty()) {
                PlannedField field = entity.fields().getFirst();
                source.append("\n                .andExpect(jsonPath(")
                        .append(javaString("$['" + field.name() + "']")).append(").value(")
                        .append(javaValue(values(entity, false).get(field.name()))).append("))");
            }
            source.append("\n                .andReturn();\n");
            if ("POST".equals(method)) {
                source.append("        JsonNode created").append(index).append(" = json.readTree(result")
                        .append(index).append(".getResponse().getContentAsString());\n")
                        .append("        id = created").append(index).append(".path(\"id\").asText();\n")
                        .append("        assertFalse(id.isBlank(), \"create response must return the generated record id\");\n");
            }
            index++;
        }
        return source.append("    }\n}\n").toString();
    }

    private Map<String, Object> values(PlannedEntity entity, boolean updated) {
        Map<String, Object> result = new LinkedHashMap<>();
        int index = 0;
        for (PlannedField field : entity.fields()) {
            result.put(field.name(), value(field.type(), updated, index++));
        }
        return result;
    }

    private Object value(String type, boolean updated, int index) {
        int sequence = (updated ? 800 : 700) + index;
        return switch (BackendNames.normalizeType(type)) {
            case "integer" -> sequence;
            case "long" -> (long) sequence;
            case "number" -> sequence + 0.5;
            case "boolean" -> !updated;
            case "date" -> updated ? "2026-12-14" : "2026-12-13";
            case "datetime" -> updated ? "2026-12-14T10:30:00" : "2026-12-13T10:30:00";
            case "uuid" -> updated ? "22222222-2222-4222-8222-222222222222" : "11111111-1111-4111-8111-111111111111";
            default -> "factory-test-" + (updated ? "updated-" : "created-") + index;
        };
    }

    private String javaValue(Object value) throws JsonProcessingException {
        return json.writeValueAsString(value);
    }

    private String pathExpression(String path) throws JsonProcessingException {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\{[^}]+}").matcher(path);
        if (!matcher.find()) return javaString(path);
        StringBuilder result = new StringBuilder();
        int from = 0;
        matcher.reset();
        while (matcher.find()) {
            result.append(javaString(path.substring(from, matcher.start()))).append(" + id + ");
            from = matcher.end();
        }
        result.append(javaString(path.substring(from)));
        return result.toString();
    }

    private String javaString(String value) throws JsonProcessingException {
        return json.writeValueAsString(value);
    }

    private boolean pathHasParameter(String path) {
        return path.contains("{");
    }

    private int statusCode(String method) {
        return switch (method) {
            case "POST" -> 201;
            case "DELETE" -> 204;
            default -> 200;
        };
    }

    private int order(ApiOperation operation) {
        String method = operation.method().toUpperCase(java.util.Locale.ROOT);
        boolean parameterized = pathHasParameter(operation.path());
        return switch (method) {
            case "POST" -> 0;
            case "GET" -> parameterized ? 2 : 1;
            case "PUT", "PATCH" -> 3;
            case "DELETE" -> 4;
            default -> 5;
        };
    }

    private <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }
}
