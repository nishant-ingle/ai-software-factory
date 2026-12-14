package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ImplementationPlan;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class BackendCrudSourceWriterTest {
    @Test
    void preservesOptionalFieldsInJavaTypesOpenApiAndSql() {
        ImplementationPlan base = GeneratedBookFixture.plan();
        List<String> source = List.of("entity:Book");
        List<ImplementationPlan.PlannedField> fields = List.of(
                new ImplementationPlan.PlannedField("title", "string", true, source),
                new ImplementationPlan.PlannedField("rating", "integer", false, source));
        ImplementationPlan.PlannedEntity baseEntity = base.entities().getFirst();
        ImplementationPlan plan = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), List.of(new ImplementationPlan.PlannedEntity(baseEntity.name(),
                        baseEntity.description(), fields, baseEntity.sourceRequirementIds())), base.apiOperations(), base.pages(),
                base.acceptanceCriteria(), base.assumptions(), base.unsupportedRequirements(), base.blockers(), base.dependencies());

        var sourceFiles = new BackendCrudSourceWriter().create(plan);
        String request = sourceFiles.get("backend/src/main/java/generated/app/book/BookRequest.java");
        String notFound = sourceFiles.get("backend/src/main/java/generated/app/book/BookNotFoundException.java");
        assertTrue(request.contains("@JsonProperty(\"title\") String title"));
        assertFalse(request.contains("@NotNull @JsonProperty(\"title\")"));
        assertTrue(request.contains("@NotNull @JsonProperty(\"rating\")"));
        assertTrue(notFound.contains("class BookNotFoundException extends ResponseStatusException"));
        assertTrue(notFound.contains("HttpStatus.NOT_FOUND"));
        assertTrue(new BackendMigrationWriter().create(plan).contains("title VARCHAR(255),"));
        assertTrue(new BackendMigrationWriter().create(plan).contains("rating INTEGER NOT NULL"));

        var contract = new BackendApiContractWriter(new ObjectMapper()).create(plan);
        var requiredFields = contract.path("components").path("schemas").path("BookInput").path("required");
        assertTrue(requiredFields.toString().contains("rating"));
        assertFalse(requiredFields.toString().contains("title"));

        var complete = new LinkedHashMap<>(GeneratedBookFixture.generatedFiles());
        complete.putAll(sourceFiles);
        complete.put(BackendSourceValidator.MIGRATION, new BackendMigrationWriter().create(plan));
        complete.put("backend/src/main/java/generated/app/book/BookRepository.java",
                new BackendRepositoryWriter().create(plan.entities().getFirst()));
        complete.put("backend/src/main/java/generated/app/ApiExceptionHandler.java", new BackendExceptionHandlerWriter().create());
        assertDoesNotThrow(() -> new BackendSourceValidator().validateComplete(plan, complete));
    }
}
