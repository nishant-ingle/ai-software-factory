package dev.softwarefactory.runs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IntegrationCheckRunnerTest {
    @TempDir Path temp;

    @Test void runsFrontendAndBackendThenExercisesContractCrudAndCleansUp() throws Exception {
        Path workspace = temp.resolve("app");
        Path backend = workspace.resolve("backend");
        Path frontend = workspace.resolve("frontend");
        Files.createDirectories(backend.resolve("src/main/java/generated/app"));
        Files.createDirectories(frontend.resolve("src"));
        Path template = Path.of("../templates/crud-app").toAbsolutePath().normalize();
        copyTree(template.resolve("backend"), backend);
        copyTree(template.resolve("frontend"), frontend);
        Files.deleteIfExists(frontend.resolve("src/App.jsx"));
        Files.writeString(frontend.resolve("vite.config.js"), "export default {};\n");
        Files.createSymbolicLink(frontend.resolve("node_modules"), Path.of("../frontend/node_modules").toAbsolutePath().normalize());
        Files.createDirectories(workspace.resolve(".factory"));
        Files.writeString(workspace.resolve(".factory/api-contract.json"), """
                {"openapi":"3.0.3","paths":{"/api/books":{"get":{},"post":{"requestBody":{"content":{"application/json":{"schema":{"$ref":"#/components/schemas/BookInput"}}}}}},"/api/books/{bookId}":{"get":{},"put":{},"delete":{}}},"components":{"schemas":{"BookInput":{"type":"object","properties":{"title":{"type":"string"},"consumedAt":{"type":"string","format":"date-time"},"publishedOn":{"type":"string","format":"date"},"amountMl":{"type":"integer"},"note":{"type":"string"}}}}}}
                """);
        var objectMapper = new ObjectMapper();
        Files.writeString(frontend.resolve("src/api.js"), new dev.softwarefactory.frontend.FrontendApiClientWriter(objectMapper)
                .create(objectMapper.readTree(workspace.resolve(".factory/api-contract.json").toFile())));
        Files.writeString(backend.resolve("src/main/java/generated/app/BookController.java"), """
                package generated.app;
                import java.util.*;
                import java.time.LocalDate;
                import java.time.LocalDateTime;
                import java.util.concurrent.atomic.AtomicLong;
                import org.springframework.http.HttpStatus;
                import org.springframework.web.bind.annotation.*;
                import org.springframework.web.server.ResponseStatusException;
                @RestController @RequestMapping("/api/books")
                class BookController {
                  private final Map<Long, Book> rows = new java.util.concurrent.ConcurrentHashMap<>();
                  private final AtomicLong ids = new AtomicLong();
                  @GetMapping List<Book> all(){ return rows.values().stream().toList(); }
                  @PostMapping @ResponseStatus(HttpStatus.CREATED) Book add(@RequestBody BookInput input){ long id=ids.incrementAndGet(); Book b=new Book(id,input.title(),input.consumedAt(),input.publishedOn(),input.amountMl(),input.note());rows.put(id,b);return b; }
                  @GetMapping("/{bookId}") Book one(@PathVariable("bookId") long bookId){return get(bookId);}
                  @PutMapping("/{bookId}") Book edit(@PathVariable("bookId") long bookId,@RequestBody BookInput input){get(bookId);Book b=new Book(bookId,input.title(),input.consumedAt(),input.publishedOn(),input.amountMl(),input.note());rows.put(bookId,b);return b;}
                  @DeleteMapping("/{bookId}") @ResponseStatus(HttpStatus.NO_CONTENT) void remove(@PathVariable("bookId") long bookId){if(rows.remove(bookId)==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
                  private Book get(long id){Book b=rows.get(id);if(b==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return b;}
                  record Book(long id,String title,LocalDateTime consumedAt,LocalDate publishedOn,Integer amountMl,String note){}
                  record BookInput(String title,LocalDateTime consumedAt,LocalDate publishedOn,Integer amountMl,String note){}
                }
                """);
        var result = new IntegrationCheckRunner(new ObjectMapper(), Duration.ofSeconds(60)).run(workspace);
        assertEquals(CommandCheckRunner.CheckStatus.PASS, result.status(), result.log());
        assertTrue(result.log().contains("frontend api client CRUD journey passed"));
        int backendPort = Integer.parseInt(result.log().replaceAll("(?s).*127\\.0\\.0\\.1:(\\d+)/api/health.*", "$1"));
        int frontendPort = Integer.parseInt(result.log().replaceAll("(?s).*Frontend Vite server reported ready on port (\\d+).*", "$1"));
        Thread.sleep(250);
        assertTrue(!connects(backendPort) && !connects(frontendPort), "Both local processes must be stopped after the smoke flow.");
    }

    private void copyTree(Path source, Path target) throws Exception {
        try (var paths = Files.walk(source)) {
            for (Path path : paths.toList()) {
                Path relative = source.relativize(path);
                if (relative.getNameCount() > 0 && java.util.Set.of("node_modules", "target", "dist", ".git")
                        .contains(relative.getName(0).toString())) continue;
                Path destination = target.resolve(relative.toString());
                if (Files.isDirectory(path)) Files.createDirectories(destination);
                else Files.copy(path, destination);
            }
        }
    }

    private boolean connects(int port) {
        try (var socket = new java.net.Socket("127.0.0.1", port)) { return true; }
        catch (Exception ignored) { return false; }
    }
}
