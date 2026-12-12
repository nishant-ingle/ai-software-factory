package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BackendRepositoryWriterTest {
    @Test
    void createsConcreteJdbcTemplateCrudRepositoryWithPreparedParameters() {
        String source = new BackendRepositoryWriter().create(GeneratedBookFixture.plan().entities().getFirst());

        assertTrue(source.contains("public class BookRepository"));
        assertTrue(source.contains("JdbcTemplate jdbc"));
        assertTrue(source.contains("findAll()"));
        assertTrue(source.contains("findById(long id)"));
        assertTrue(source.contains("create(BookRequest request)"));
        assertTrue(source.contains("update(long id, BookRequest request)"));
        assertTrue(source.contains("delete(long id)"));
        assertTrue(source.contains("WHERE id=?"));
        assertTrue(source.contains("statement.setObject(1, request.title())"));
    }
}
