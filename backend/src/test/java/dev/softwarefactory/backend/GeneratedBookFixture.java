package dev.softwarefactory.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.testing.TestAuthoringManifest;
import dev.softwarefactory.testing.TestAuthoringManifest.ApiCheck;
import dev.softwarefactory.testing.TestAuthoringManifest.Artifact;
import dev.softwarefactory.testing.TestAuthoringManifest.CriterionDisposition;
import dev.softwarefactory.testing.TestAuthoringManifest.Persisted;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

final class GeneratedBookFixture {
    static final String TEST_PATH = "backend/src/test/java/generated/app/book/BookApiTest.java";

    private GeneratedBookFixture() {}

    static ImplementationPlan plan() {
        List<String> criterion = List.of("AC-CRUD");
        List<String> source = List.of("entity:Book");
        List<ImplementationPlan.ApiOperation> operations = List.of(
                new ImplementationPlan.ApiOperation("Book", "List books", "GET", "/api/books", "List books", source, criterion),
                new ImplementationPlan.ApiOperation("Book", "Get book", "GET", "/api/books/{id}", "Get a book", source, criterion),
                new ImplementationPlan.ApiOperation("Book", "Create book", "POST", "/api/books", "Create a book", source, criterion),
                new ImplementationPlan.ApiOperation("Book", "Update book", "PUT", "/api/books/{id}", "Update a book", source, criterion),
                new ImplementationPlan.ApiOperation("Book", "Delete book", "DELETE", "/api/books/{id}", "Delete a book", source, criterion));
        return new ImplementationPlan("1.0", "Book shelf", "Track a personal book collection", List.of("entity:Book"),
                List.of(new ImplementationPlan.PlannedEntity("Book", "A saved book", List.of(
                        new ImplementationPlan.PlannedField("title", "string", source),
                        new ImplementationPlan.PlannedField("rating", "integer", source)), source)),
                operations, List.of(), List.of(new ImplementationPlan.AcceptanceCriterion("AC-CRUD",
                        "Readers can create, view, update, and remove books", source)), List.of(), List.of(), List.of(), List.of());
    }

    static String integrationTest() {
        return """
                package generated.app.book;

                import static org.junit.jupiter.api.Assertions.assertEquals;
                import static org.junit.jupiter.api.Assertions.assertTrue;
                import com.fasterxml.jackson.databind.JsonNode;
                import com.fasterxml.jackson.databind.ObjectMapper;
                import java.net.URI;
                import java.net.http.HttpClient;
                import java.net.http.HttpRequest;
                import java.net.http.HttpResponse;
                import org.junit.jupiter.api.Test;
                import org.springframework.boot.builder.SpringApplicationBuilder;
                import org.springframework.boot.web.context.WebServerApplicationContext;
                import org.springframework.context.ConfigurableApplicationContext;
                import generated.app.GeneratedApplication;

                class BookApiTest {
                    private static final ObjectMapper JSON = new ObjectMapper();
                    private static final HttpClient HTTP = HttpClient.newHttpClient();

                    @Test
                    void supportsCrudAndRejectsInvalidInput() throws Exception {
                        try (ConfigurableApplicationContext app = new SpringApplicationBuilder(GeneratedApplication.class)
                                .properties("server.port=0", "spring.datasource.url=jdbc:h2:mem:booktest;DB_CLOSE_DELAY=-1")
                                .run("--server.port=0")) {
                            int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                            URI base = URI.create("http://localhost:" + port + "/api/books");
                            HttpResponse<String> created = send("POST", base, "{\\\"title\\\":\\\"Dune\\\",\\\"rating\\\":5}");
                            assertEquals(201, created.statusCode());
                            JsonNode book = JSON.readTree(created.body());
                            assertEquals("Dune", book.path("title").asText());
                            String id = book.path("id").asText();
                            URI bookUri = URI.create(base + "/" + id);

                            HttpResponse<String> listed = send("GET", base, null);
                            assertEquals(200, listed.statusCode());
                            assertEquals("Dune", JSON.readTree(listed.body()).get(0).path("title").asText());
                            assertEquals(200, send("GET", bookUri, null).statusCode());
                            HttpResponse<String> updated = send("PUT", bookUri,
                                    "{\\\"title\\\":\\\"Dune Messiah\\\",\\\"rating\\\":4}");
                            assertEquals(200, updated.statusCode());
                            assertEquals("Dune Messiah", JSON.readTree(updated.body()).path("title").asText());
                            HttpResponse<String> invalid = send("POST", base, "{\\\"title\\\":\\\" \\\",\\\"rating\\\":5}");
                            assertEquals(400, invalid.statusCode());
                            assertTrue(JSON.readTree(invalid.body()).path("fieldErrors").has("title"));
                            assertEquals(204, send("DELETE", bookUri, null).statusCode());
                            assertEquals(404, send("GET", bookUri, null).statusCode());
                        }
                    }

                    private static HttpResponse<String> send(String method, URI uri, String body) throws Exception {
                        HttpRequest.Builder request = HttpRequest.newBuilder(uri).header("Content-Type", "application/json");
                        if (body == null) request.method(method, HttpRequest.BodyPublishers.noBody());
                        else request.method(method, HttpRequest.BodyPublishers.ofString(body));
                        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
                    }
                }
                """;
    }

    static String testManifestJson() throws Exception {
        String contents = integrationTest();
        String hash = sha256(contents);
        Persisted manifest = new Persisted("1.0", "1.0",
                List.of(new CriterionDisposition("AC-CRUD", "AUTOMATED", "")),
                List.of(new Artifact(TEST_PATH, "BACKEND_INTEGRATION", List.of("AC-CRUD"), "RED", hash)), 1, 0);
        return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(manifest);
    }

    static Map<String, String> generatedFiles() {
        var files = new java.util.LinkedHashMap<>(Map.ofEntries(
                Map.entry("backend/src/main/java/generated/app/book/Book.java", """
                        package generated.app.book;
                        public record Book(Long id, String title, Integer rating) {}
                        """),
                Map.entry("backend/src/main/java/generated/app/book/BookRequest.java", """
                        package generated.app.book;
                        import com.fasterxml.jackson.annotation.JsonProperty;
                        import jakarta.validation.constraints.NotBlank;
                        import jakarta.validation.constraints.NotNull;
                        public record BookRequest(@JsonProperty("title") @NotBlank String title,
                                                  @JsonProperty("rating") @NotNull Integer rating) {}
                        """),
                Map.entry("backend/src/main/java/generated/app/book/BookRepository.java", """
                        package generated.app.book;
                        import java.sql.Statement;
                        import java.util.List;
                        import java.util.Optional;
                        import org.springframework.jdbc.core.JdbcTemplate;
                        import org.springframework.jdbc.core.RowMapper;
                        import org.springframework.jdbc.support.GeneratedKeyHolder;
                        import org.springframework.jdbc.support.KeyHolder;
                        import org.springframework.stereotype.Repository;
                        @Repository
                        public class BookRepository {
                            private final JdbcTemplate jdbc;
                            private final RowMapper<Book> mapper = (rs, row) -> new Book(rs.getLong("id"), rs.getString("title"), rs.getInt("rating"));
                            public BookRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
                            public List<Book> findAll() { return jdbc.query("SELECT id,title,rating FROM app_book ORDER BY id", mapper); }
                            public Optional<Book> findById(long id) { return jdbc.query("SELECT id,title,rating FROM app_book WHERE id=?", mapper, id).stream().findFirst(); }
                            public Book create(BookRequest request) {
                                KeyHolder key = new GeneratedKeyHolder();
                                jdbc.update(connection -> {
                                    var statement = connection.prepareStatement("INSERT INTO app_book(title,rating) VALUES (?,?)", Statement.RETURN_GENERATED_KEYS);
                                    statement.setString(1, request.title()); statement.setInt(2, request.rating()); return statement;
                                }, key);
                                return findById(key.getKey().longValue()).orElseThrow();
                            }
                            public int update(long id, BookRequest request) {
                                return jdbc.update("UPDATE app_book SET title=?,rating=? WHERE id=?", request.title(), request.rating(), id);
                            }
                            public int delete(long id) { return jdbc.update("DELETE FROM app_book WHERE id=?", id); }
                        }
                        """),
                Map.entry("backend/src/main/java/generated/app/book/BookService.java", """
                        package generated.app.book;
                        import java.util.List;
                        import org.springframework.http.HttpStatus;
                        import org.springframework.stereotype.Service;
                        import org.springframework.web.server.ResponseStatusException;
                        @Service
                        public class BookService {
                            private final BookRepository repository;
                            public BookService(BookRepository repository) { this.repository = repository; }
                            public List<Book> findAll() { return repository.findAll(); }
                            public Book findById(long id) { return repository.findById(id).orElseThrow(() -> missing()); }
                            public Book create(BookRequest request) { return repository.create(request); }
                            public Book update(long id, BookRequest request) {
                                if (!repository.update(id, request)) throw missing();
                                return findById(id);
                            }
                            public void delete(long id) {
                                if (!repository.delete(id)) throw missing();
                            }
                            private ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Book not found"); }
                        }
                        """),
                Map.entry("backend/src/main/java/generated/app/book/BookController.java", """
                        package generated.app.book;
                        import jakarta.validation.Valid;
                        import java.net.URI;
                        import java.util.List;
                        import org.springframework.http.ResponseEntity;
                        import org.springframework.web.bind.annotation.DeleteMapping;
                        import org.springframework.web.bind.annotation.GetMapping;
                        import org.springframework.web.bind.annotation.PathVariable;
                        import org.springframework.web.bind.annotation.PostMapping;
                        import org.springframework.web.bind.annotation.PutMapping;
                        import org.springframework.web.bind.annotation.RequestMapping;
                        import org.springframework.web.bind.annotation.RequestBody;
                        import org.springframework.web.bind.annotation.RestController;
                        @RestController
                        @RequestMapping("/api/books")
                        public class BookController {
                            private final BookService service;
                            public BookController(BookService service) { this.service = service; }
                            @GetMapping public List<Book> list() { return service.findAll(); }
                            @GetMapping("/{id}") public Book get(@PathVariable long id) { return service.findById(id); }
                            @PostMapping public ResponseEntity<Book> create(@Valid @RequestBody BookRequest request) {
                                Book saved = service.create(request); return ResponseEntity.created(URI.create("/api/books/" + saved.id())).body(saved);
                            }
                            @PutMapping("/{id}") public Book update(@PathVariable long id, @Valid @RequestBody BookRequest request) {
                                return service.update(id, request);
                            }
                            @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable long id) {
                                service.delete(id); return ResponseEntity.noContent().build();
                            }
                        }
                        """),
                Map.entry("backend/src/main/java/generated/app/ApiExceptionHandler.java", """
                        package generated.app;
                        import java.util.Map;
                        import java.util.stream.Collectors;
                        import org.springframework.http.HttpStatus;
                        import org.springframework.http.ResponseEntity;
                        import org.springframework.web.bind.MethodArgumentNotValidException;
                        import org.springframework.web.bind.annotation.ExceptionHandler;
                        import org.springframework.web.bind.annotation.RestControllerAdvice;
                        import org.springframework.web.server.ResponseStatusException;
                        @RestControllerAdvice
                        public class ApiExceptionHandler {
                            public record ApiError(String message, Map<String,String> fieldErrors) {}
                            @ExceptionHandler(MethodArgumentNotValidException.class)
                            ResponseEntity<ApiError> invalid(MethodArgumentNotValidException error) {
                                var fields = error.getBindingResult().getFieldErrors().stream().collect(Collectors.toMap(
                                    item -> item.getField(), item -> item.getDefaultMessage(), (first, next) -> first));
                                return ResponseEntity.badRequest().body(new ApiError("Validation failed", fields));
                            }
                            @ExceptionHandler(ResponseStatusException.class)
                            ResponseEntity<ApiError> status(ResponseStatusException error) {
                                HttpStatus status = HttpStatus.valueOf(error.getStatusCode().value());
                                return ResponseEntity.status(status).body(new ApiError(error.getReason(), Map.of()));
                            }
                        }
                        """),
                Map.entry(BackendSourceValidator.MIGRATION, """
                        CREATE TABLE app_book (
                            id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                            title VARCHAR(255) NOT NULL,
                            rating INTEGER NOT NULL
                        );
                        """)));
        files.put("backend/src/main/java/generated/app/book/BookRepository.java",
                new BackendRepositoryWriter().create(plan().entities().getFirst()));
        files.put(BackendSourceValidator.MIGRATION, new BackendMigrationWriter().create(plan()));
        files.put("backend/src/main/java/generated/app/ApiExceptionHandler.java", new BackendExceptionHandlerWriter().create());
        return Map.copyOf(files);
    }

    static Map<String, String> generatedAgentFiles() {
        return generatedFiles().entrySet().stream()
                .filter(entry -> !BackendSourceValidator.isMigrationPath(entry.getKey()) && !entry.getKey().endsWith("Repository.java")
                        && !entry.getKey().endsWith("ApiExceptionHandler.java"))
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    static String sha256(String contents) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
