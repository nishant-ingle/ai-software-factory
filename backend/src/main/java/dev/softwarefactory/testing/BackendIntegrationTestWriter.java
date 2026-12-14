package dev.softwarefactory.testing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendNames;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ReadOnlyCollectionPlanClassifier;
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
        boolean readOnlyCollection = isReadOnlyCollectionPlan(plan);
        for (PlannedEntity entity : plan.entities()) {
            List<ApiOperation> entityOperations = plan.apiOperations().stream()
                    .filter(operation -> operation.entity().equals(entity.name()))
                    .sorted(java.util.Comparator.comparingInt(operation -> order(operation, readOnlyCollection)))
                    .toList();
            List<ApiOperation> operations = entityOperations;
            if (operations.isEmpty()) continue;
            String className = BackendNames.className(entity.name()) + "ContractIntegrationTest";
            String packageName = BackendNames.packageName(entity.name());
            String path = "backend/src/test/java/generated/app/" + packageName + "/" + className + ".java";
            String source = source(className, entity, operations, plan, readOnlyCollection);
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

    private String source(String className, PlannedEntity entity, List<ApiOperation> operations,
            ImplementationPlan plan, boolean readOnlyCollection)
            throws JsonProcessingException {
        Map<String, Object> initialValues = values(entity, false, plan);
        Map<String, Object> updatedValues = values(entity, true, plan);
        String initialJson = javaString(json.writeValueAsString(initialValues));
        String updatedJson = javaString(json.writeValueAsString(updatedValues));
        StringBuilder source = new StringBuilder("package generated.app.")
                .append(BackendNames.packageName(entity.name())).append(";\n\n")
                .append("import static org.junit.jupiter.api.Assertions.assertEquals;\n")
                .append("import static org.junit.jupiter.api.Assertions.assertFalse;\n")
                .append("import static org.junit.jupiter.api.Assertions.assertTrue;\n")
                .append("import static org.springframework.http.MediaType.APPLICATION_JSON;\n")
                .append("import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;\n")
                .append("import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;\n")
                .append("import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;\n\n")
                .append("import com.fasterxml.jackson.databind.JsonNode;\n")
                .append("import com.fasterxml.jackson.databind.ObjectMapper;\n")
                .append("import java.util.ArrayList;\n")
                .append("import java.util.HashSet;\n")
                .append("import java.util.List;\n")
                .append("import java.util.Set;\n")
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
                        .append(javaValue(initialValues.get(field.name()))).append("))");
            }
            source.append("\n                .andReturn();\n");
            if ("GET".equals(method) && !pathHasParameter(operation.path()) && readOnlyCollection) {
                source.append("        JsonNode collection").append(index).append(" = json.readTree(result")
                        .append(index).append(".getResponse().getContentAsString());\n")
                        .append("        assertTrue(collection").append(index).append(".isArray(), \"BACKEND: collection GET must return a JSON array\");\n");
                appendReadOnlyCollectionAssertions(source, collectionIndex(index), entity, plan);
            }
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

    private Map<String, Object> values(PlannedEntity entity, boolean updated, ImplementationPlan plan) {
        Map<String, Object> result = new LinkedHashMap<>();
        int index = 0;
        for (PlannedField field : entity.fields()) {
            result.put(field.name(), value(entity, field, updated, index++, plan));
        }
        return result;
    }

    private Object value(PlannedEntity entity, PlannedField field, boolean updated, int index,
            ImplementationPlan plan) {
        String fieldName = field.name().toLowerCase(java.util.Locale.ROOT);
        if (isAnimatedSelectorPlan(plan) && (fieldName.equals("name") || fieldName.endsWith("name"))) {
            List<String> options = supportedFigureNames(plan);
            if (!options.isEmpty()) return options.get(Math.min(updated ? 1 : 0, options.size() - 1));
        }
        if (isCatBreedPlan(plan) && (fieldName.equals("name") || fieldName.contains("breed"))) {
            return updated ? "American Shorthair" : "Abyssinian";
        }
        if (isCatBreedPlan(plan) && (fieldName.contains("photo") || fieldName.contains("image"))) {
            return "https://example.test/cat-breed-" + (updated ? "updated" : "created") + ".jpg";
        }
        int sequence = (updated ? 800 : 700) + index;
        return switch (BackendNames.normalizeType(field.type())) {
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

    private boolean isCatBreedPlan(ImplementationPlan plan) {
        String scope = plan.appName() + " " + plan.purpose() + " "
                + safe(plan.pages()).stream().map(page -> page.name() + " " + page.description())
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.acceptanceCriteria()).stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" "));
        return PatternText.CAT_BREED.matcher(scope).find();
    }

    private boolean isAnimatedSelectorPlan(ImplementationPlan plan) {
        String scope = plan.appName() + " " + plan.purpose() + " "
                + safe(plan.pages()).stream().map(page -> page.name() + " " + page.description())
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.acceptanceCriteria()).stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" "));
        return java.util.regex.Pattern.compile("(?i)\\b(select|selection|selector|choose|choice|pick)\\b").matcher(scope).find()
                && java.util.regex.Pattern.compile("(?i)\\b(three\\.?js|3d|walk|walking|roam|roaming|wander|wandering|animation)\\b")
                        .matcher(scope).find();
    }

    private List<String> supportedFigureNames(ImplementationPlan plan) {
        String scope = plan.appName() + " " + plan.purpose() + " "
                + safe(plan.pages()).stream().map(page -> page.name() + " " + page.description())
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.acceptanceCriteria()).stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + safe(plan.apiOperations()).stream().map(ApiOperation::description)
                        .collect(java.util.stream.Collectors.joining(" "));
        return List.of("Horse", "Dog", "Cat").stream()
                .filter(name -> java.util.regex.Pattern.compile("(?i)\\b" + name + "\\b").matcher(scope).find())
                .toList();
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

    private void appendReadOnlyCollectionAssertions(StringBuilder source, String collectionVariable,
            PlannedEntity entity, ImplementationPlan plan) throws JsonProcessingException {
        List<String> options = isAnimatedSelectorPlan(plan) ? supportedFigureNames(plan) : List.of();
        if (!options.isEmpty()) {
            String nameField = entity.fields().stream().map(PlannedField::name)
                    .filter(name -> name.equalsIgnoreCase("name") || name.toLowerCase(java.util.Locale.ROOT).endsWith("name"))
                    .findFirst().orElse(entity.fields().isEmpty() ? "name" : entity.fields().getFirst().name());
            source.append("        assertFalse(").append(collectionVariable)
                    .append(".isEmpty(), \"BACKEND: supported figures must be preloaded\");\n")
                    .append("        List<String> supportedNames = new ArrayList<>();\n")
                    .append("        ").append(collectionVariable).append(".forEach(record -> supportedNames.add(record.path(")
                    .append(javaString(nameField)).append(").asText()));\n")
                    .append("        assertEquals(Set.of(");
            for (int i = 0; i < options.size(); i++) {
                if (i > 0) source.append(", ");
                source.append(javaString(options.get(i)));
            }
            source.append("), new HashSet<>(supportedNames), \"BACKEND: preloaded selector values must match confirmed options\");\n")
                    .append("        assertEquals(").append(options.size())
                    .append(", supportedNames.size(), \"BACKEND: selector must not return duplicate options\");\n");
        } else if (isCatBreedPlan(plan)) {
            source.append("        assertTrue(").append(collectionVariable)
                    .append(".size() >= 50 && ").append(collectionVariable)
                    .append(".size() <= 100, \"BACKEND: cat catalog must contain between 50 and 100 locally loaded breeds\");\n")
                    .append("        for (JsonNode breed : ").append(collectionVariable).append(") {\n");
            for (PlannedField field : entity.fields()) {
                source.append("            assertTrue(breed.hasNonNull(").append(javaString(field.name()))
                        .append("), \"BACKEND: cat catalog record is missing a required field\");\n");
            }
            source.append("        }\n");
        } else {
            source.append("        assertFalse(").append(collectionVariable)
                    .append(".isEmpty(), \"BACKEND: read-only catalog must have preloaded records\");\n");
        }
    }

    private String collectionIndex(int operationIndex) {
        return "collection" + operationIndex;
    }

    private int order(ApiOperation operation, boolean readOnlyCollection) {
        String method = operation.method().toUpperCase(java.util.Locale.ROOT);
        boolean parameterized = pathHasParameter(operation.path());
        if (readOnlyCollection && "GET".equals(method) && !parameterized) return -1;
        return switch (method) {
            case "POST" -> 0;
            case "GET" -> parameterized ? 2 : 1;
            case "PUT", "PATCH" -> 3;
            case "DELETE" -> 4;
            default -> 5;
        };
    }

    private boolean isReadOnlyCollectionPlan(ImplementationPlan plan) {
        return ReadOnlyCollectionPlanClassifier.matches(plan);
    }

    private <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }

    private static final class PatternText {
        private static final java.util.regex.Pattern CAT_BREED =
                java.util.regex.Pattern.compile("(?i)\\bcat\\s+breeds?\\b|\\bbreeds?\\s+of\\s+cats\\b");
    }
}
