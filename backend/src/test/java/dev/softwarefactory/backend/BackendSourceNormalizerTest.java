package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BackendSourceNormalizerTest {
    private final BackendSourceNormalizer normalizer = new BackendSourceNormalizer();

    @Test
    void convertsLegacyValidationImportsToJakarta() {
        var normalized = normalizer.normalize(new BackendGeneration.GeneratedFile(
                "backend/src/main/java/generated/app/book/BookController.java",
                "package generated.app.book;\nimport javax.validation.Valid;\nclass BookController { void save(@Valid Object body) {} }"));

        assertTrue(normalized.contents().contains("import jakarta.validation.Valid;"));
        assertFalse(normalized.contents().contains("javax.validation"));
    }

    @Test
    void addsJakartaValidImportWhenTheAgentOmitsIt() {
        var normalized = normalizer.normalize(new BackendGeneration.GeneratedFile(
                "backend/src/main/java/generated/app/book/BookController.java",
                "package generated.app.book;\nclass BookController { void save(@Valid Object body) {} }"));

        assertTrue(normalized.contents().contains("import jakarta.validation.Valid;"));
    }

    @Test
    void rewritesConditionalThrowExpressionsIntoValidBooleanUpdateMethods() {
        var normalized = normalizer.normalize(new BackendGeneration.GeneratedFile(
                "backend/src/main/java/generated/app/librarybook/LibraryBookService.java",
                "package generated.app.librarybook;\nclass LibraryBookService {\n"
                        + "    boolean update(long id, Request request) {\n"
                        + "        return repository.update(id, request) || throw new LibraryBookNotFoundException(id);\n"
                        + "    }\n}"));

        assertTrue(normalized.contents().contains("if (!(repository.update(id, request))) {"));
        assertTrue(normalized.contents().contains("throw new LibraryBookNotFoundException(id);"));
        assertTrue(normalized.contents().contains("return true;"));
        assertFalse(normalized.contents().contains("|| throw"));
    }

    @Test
    void rewritesInvalidResponseEntityUpdateTernariesIntoTypedReturns() {
        var normalized = normalizer.normalize(new BackendGeneration.GeneratedFile(
                "backend/src/main/java/generated/app/intake/IntakeController.java",
                "package generated.app.intake;\nclass IntakeController {\n"
                        + "    ResponseEntity<Intake> update(long identifier, IntakeRequest request) {\n"
                        + "        return ResponseEntity.ok(service.update(identifier, request) ? service.findById(identifier) : ResponseEntity.notFound().build());\n"
                        + "    }\n}"));

        assertTrue(normalized.contents().contains("if (!service.update(identifier, request)) {"));
        assertTrue(normalized.contents().contains("return ResponseEntity.notFound().build();"));
        assertTrue(normalized.contents().contains("return ResponseEntity.ok(service.findById(identifier));"));
        assertFalse(normalized.contents().contains("? service.findById"));
    }
}
