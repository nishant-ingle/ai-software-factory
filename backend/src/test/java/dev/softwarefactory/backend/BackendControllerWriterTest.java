package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.util.List;
import org.junit.jupiter.api.Test;

class BackendControllerWriterTest {
    private final BackendControllerWriter writer = new BackendControllerWriter();

    @Test
    void readOnlyPlanWritesOnlyItsCollectionGetRoute() {
        var entity = new PlannedEntity("SupportedFigure", "Supported options",
                List.of(new PlannedField("name", "string", List.of())), List.of("entity:SupportedFigure"));
        var plan = plan(entity, List.of(new ApiOperation("SupportedFigure", "List figures", "GET",
                "/api/supported-figures", "Return the supported figures", List.of(), List.of("AC-1"))));

        String source = writer.create(plan, entity);

        assertTrue(source.contains("@GetMapping(\"/api/supported-figures\")"));
        assertTrue(source.contains("public List<SupportedFigure> getAll()"));
        assertFalse(source.contains("@PostMapping"));
        assertFalse(source.contains("@PutMapping"));
        assertFalse(source.contains("@DeleteMapping"));
    }

    @Test
    void crudPlanWritesExactlyTheFivePlannedRoutes() {
        var entity = new PlannedEntity("Book", "Saved book",
                List.of(new PlannedField("title", "string", List.of())), List.of("entity:Book"));
        List<ApiOperation> operations = List.of(
                new ApiOperation("Book", "List", "GET", "/api/books", "List books", List.of(), List.of("AC-1")),
                new ApiOperation("Book", "Get", "GET", "/api/books/{identifier}", "Get book", List.of(), List.of("AC-1")),
                new ApiOperation("Book", "Create", "POST", "/api/books", "Create book", List.of(), List.of("AC-1")),
                new ApiOperation("Book", "Update", "PUT", "/api/books/{identifier}", "Update book", List.of(), List.of("AC-1")),
                new ApiOperation("Book", "Delete", "DELETE", "/api/books/{identifier}", "Delete book", List.of(), List.of("AC-1")));

        String source = writer.create(plan(entity, operations), entity);

        assertEquals(2, occurrences(source, "@GetMapping("));
        assertEquals(1, occurrences(source, "@PostMapping("));
        assertEquals(1, occurrences(source, "@PutMapping("));
        assertEquals(1, occurrences(source, "@DeleteMapping("));
        assertTrue(source.contains("@PathVariable(\"identifier\") long identifier"));
        assertTrue(source.contains("@Valid @RequestBody BookRequest request"));
    }

    private ImplementationPlan plan(PlannedEntity entity, List<ApiOperation> operations) {
        return new ImplementationPlan("1.0", "Test app", "Test purpose", List.of(), List.of(entity), operations,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private int occurrences(String text, String value) {
        return (text.length() - text.replace(value, "").length()) / value.length();
    }
}
