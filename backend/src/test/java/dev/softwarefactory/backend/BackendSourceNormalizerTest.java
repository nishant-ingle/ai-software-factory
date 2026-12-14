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
}
