package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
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

    @Test
    void normalizesGeneratedControllerRoutesToTheValidatedOpenApiContract() {
        String path = "backend/src/main/java/generated/app/book/BookController.java";
        String source = """
                package generated.app.book;
                import org.springframework.web.bind.annotation.*;
                @RestController
                @RequestMapping("/api/books")
                class BookController {
                    @GetMapping(produces = "application/json") void list() {}
                    @PostMapping(consumes = "application/json") void create(@Valid Object body) {}
                    @GetMapping(value = "{/identifier}", produces = "application/json") void get(@PathVariable long id) {}
                    @PutMapping(value = "{identifier}", consumes = "application/json") void update(@PathVariable("id") long id, @Valid Object body) {}
                    @DeleteMapping("{identifier}") void delete(@PathVariable(name = "id") long id) {}
                }
                """;

        String normalized = normalizer.normalize(new BackendGeneration.GeneratedFile(path, source), GeneratedBookFixture.plan()).contents();
        Map<String, String> generated = new LinkedHashMap<>(GeneratedBookFixture.generatedFiles());
        generated.put(path, normalized);

        new BackendSourceValidator().validateComplete(GeneratedBookFixture.plan(), generated);

        assertTrue(normalized.contains("@GetMapping(value = \"/api/books\", produces = \"application/json\")"));
        assertTrue(normalized.contains("@GetMapping(value = \"/api/books/{id}\", produces = \"application/json\")"), normalized);
        assertTrue(normalized.contains("@PutMapping(value = \"/api/books/{id}\", consumes = \"application/json\")"));
        assertTrue(normalized.contains("@DeleteMapping(\"/api/books/{id}\")"));
        assertTrue(normalized.contains("get(@PathVariable(\"id\") long id)"), normalized);
        assertTrue(normalized.contains("update(@PathVariable(\"id\") long id"), normalized);
        assertTrue(normalized.contains("delete(@PathVariable(\"id\") long id)"), normalized);
    }

    @Test
    void replacesUnsupportedRequiredArgsConstructorWithPlainJavaConstructor() {
        String source = """
                package generated.app.book;
                import lombok.RequiredArgsConstructor;
                import org.springframework.stereotype.Service;
                @Service
                @RequiredArgsConstructor
                public class BookService {
                    private final BookRepository repository;
                }
                """;

        String normalized = normalizer.normalize(new BackendGeneration.GeneratedFile(
                "backend/src/main/java/generated/app/book/BookService.java", source)).contents();

        assertFalse(normalized.contains("@RequiredArgsConstructor"), normalized);
        assertFalse(normalized.contains("lombok.RequiredArgsConstructor"), normalized);
        assertTrue(normalized.contains("public BookService(BookRepository repository)"), normalized);
        assertTrue(normalized.contains("this.repository = repository;"), normalized);
    }
}
