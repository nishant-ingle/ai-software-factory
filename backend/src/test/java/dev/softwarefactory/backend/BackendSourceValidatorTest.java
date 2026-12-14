package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.softwarefactory.planning.ImplementationPlan;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class BackendSourceValidatorTest {
    private final BackendSourceValidator validator = new BackendSourceValidator();

    @Test
    void acceptsCompleteBackendWhenEveryRouteMatchesPlanExactly() {
        assertDoesNotThrow(() -> validator.validateComplete(GeneratedBookFixture.plan(), GeneratedBookFixture.generatedFiles()));
    }

    @Test
    void readsRouteAttributesWhenMappingsAlsoDeclareConsumesAndProduces() {
        var source = new LinkedHashMap<>(GeneratedBookFixture.generatedFiles());
        String path = "backend/src/main/java/generated/app/book/BookController.java";
        source.put(path, source.get(path)
                .replace("@PostMapping public", "@PostMapping(consumes = \"application/json\", produces = \"application/json\") public")
                .replace("@PutMapping(\"/{id}\")", "@PutMapping(value = \"{id}\", consumes = \"application/json\", produces = \"application/json\")"));

        assertDoesNotThrow(() -> validator.validateComplete(GeneratedBookFixture.plan(), source));
    }

    @Test
    void rejectsUnplannedRouteAndMissingPlannedRoute() {
        var source = new LinkedHashMap<>(GeneratedBookFixture.generatedFiles());
        String path = "backend/src/main/java/generated/app/book/BookController.java";
        source.put(path, source.get(path).replace("@GetMapping public List<Book> list()",
                "@GetMapping(\"/mystery\") public List<Book> list()"));

        assertThrows(IllegalArgumentException.class, () -> validator.validateComplete(GeneratedBookFixture.plan(), source));
    }

    @Test
    void rejectsDuplicateHttpMethodAndPathEvenWhenTheSetOfRoutesLooksCorrect() {
        var source = new LinkedHashMap<>(GeneratedBookFixture.generatedFiles());
        String path = "backend/src/main/java/generated/app/book/BookController.java";
        source.put(path, source.get(path).replace("\n}", "\n    @PostMapping\n    public void preload(@RequestBody java.util.List<BookRequest> books) {}\n}\n"));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> validator.validateComplete(GeneratedBookFixture.plan(), source));

        assertTrue(error.getMessage().contains("mappings must exactly match"));
    }

    @Test
    void requiresAValidationConstraintOnEveryPlannedRequestField() {
        var source = new LinkedHashMap<>(GeneratedBookFixture.generatedFiles());
        String path = "backend/src/main/java/generated/app/book/BookRequest.java";
        source.put(path, source.get(path).replace("@JsonProperty(\"rating\") @NotNull Integer rating",
                "@JsonProperty(\"rating\") Integer rating"));

        assertThrows(IllegalArgumentException.class, () -> validator.validateComplete(GeneratedBookFixture.plan(), source));
    }

    @Test
    void rejectsFilesOutsideBackendAndCredentialLikeValues() {
        assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(
                new BackendGeneration.GeneratedFile("frontend/src/App.jsx", "export default function App() {}"))));
        assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(
                new BackendGeneration.GeneratedFile("backend/src/main/java/generated/app/ApiSecret.java",
                        "package generated.app; class ApiSecret { String key = \\\"sk-abcdefghijklmnopqrstuvwxyz0123456789\\\"; }"))));
        assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(
                new BackendGeneration.GeneratedFile(BackendSourceValidator.MIGRATION, "-- sk-abcdefghijklmnopqrstuvwxyz0123456789"))));
    }

    @Test
    void rejectsStartupConfigurationEmbeddedInAgentServiceOutput() {
        String service = "package generated.app.book;\n"
                + "import org.springframework.stereotype.Service;\n"
                + "import org.springframework.context.annotation.Bean;\n"
                + "@Service class BookService {}\n"
                + "@Configuration class DataLoader { @Bean public void loadInitialData() {} }\n";

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(
                new BackendGeneration.GeneratedFile("backend/src/main/java/generated/app/book/BookService.java", service))));

        assertTrue(error.getMessage().contains("must not declare startup configuration"));
    }

    @Test
    void backendAgentCannotWriteMigrationsBecauseFactoryDerivesThemFromThePlan() {
        assertTrue(BackendSourceValidator.isMigrationPath("backend/src/main/resources/db/migration/V1__books.sql"));
        assertFalse(BackendSourceValidator.isMigrationPath("backend/src/main/resources/db/migration/schema.sql"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateDelta(List.of(new BackendGeneration.GeneratedFile(
                "backend/src/main/resources/db/migration/V1__books.sql", "CREATE TABLE app_book (id BIGINT PRIMARY KEY);"))));
    }

    @Test
    void rejectsPlanFieldsThatCannotMapToSupportedJavaAndSqlTypes() {
        ImplementationPlan plan = GeneratedBookFixture.plan();
        var entity = plan.entities().getFirst();
        var fields = List.of(new ImplementationPlan.PlannedField("title", "string", List.of("entity:Book")),
                new ImplementationPlan.PlannedField("rating", "money-ish", List.of("entity:Book")));
        ImplementationPlan invalid = new ImplementationPlan(plan.schemaVersion(), plan.appName(), plan.purpose(),
                plan.sourceRequirementIds(), List.of(new ImplementationPlan.PlannedEntity(entity.name(), entity.description(), fields,
                        entity.sourceRequirementIds())), plan.apiOperations(), plan.pages(), plan.acceptanceCriteria(), plan.assumptions(),
                plan.unsupportedRequirements(), plan.blockers(), plan.dependencies());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new BackendApiContractWriter(new com.fasterxml.jackson.databind.ObjectMapper()).write(invalid));
        assertTrue(error.getMessage().contains("Unsupported CRUD field type 'money-ish'"));
    }

    @Test
    void mapsCounterLikeScalarTypesToInteger() {
        assertEquals("integer", BackendNames.normalizeType("count"));
        assertEquals("integer", BackendNames.normalizeType("counter"));
        assertEquals("integer", BackendNames.normalizeType("quantity"));
    }
}
