package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BackendRepositoryWriterTest {
    @Test
    void selectorOptionsArePreloadedIdempotentlyWhenTheRepositoryStarts() {
        var entity = new PlannedEntity("SupportedFigure", "Supported options",
                List.of(new PlannedField("name", "string", List.of())), List.of("entity:SupportedFigure"));

        String source = new BackendRepositoryWriter().create(entity, List.of("Horse", "Dog", "Cat"));

        assertTrue(source.contains("this.preloadSupportedFigures();"));
        assertTrue(source.contains("INSERT INTO app_supported_figure(name) SELECT ? WHERE NOT EXISTS"));
        assertTrue(source.contains("\"Horse\", \"Horse\""));
        assertTrue(source.contains("\"Dog\", \"Dog\""));
        assertTrue(source.contains("\"Cat\", \"Cat\""));
        assertFalse(source.contains("POST /api/supported-figures"));
    }

    @Test
    void catalogRecordsAreInsertedIdempotentlyWithEveryPlannedField() {
        var entity = new PlannedEntity("CatBreed", "Cat breed catalog", List.of(
                new PlannedField("name", "string", List.of()),
                new PlannedField("photo", "string", List.of()),
                new PlannedField("behavior", "string", List.of())), List.of("entity:CatBreed"));
        List<Map<String, String>> records = List.of(
                Map.of("name", "Maine Coon", "photo", "data:image/svg+xml,%3Csvg%3E", "behavior", "Gentle and fluffy"),
                Map.of("name", "Siberian", "photo", "data:image/svg+xml,%3Csvg%3E", "behavior", "Affectionate"));

        String source = new BackendRepositoryWriter().create(entity, List.of(), records);

        assertTrue(source.contains("this.preloadCatBreedCatalog();"));
        assertTrue(source.contains("INSERT INTO app_cat_breed(name,photo,behavior) SELECT ?,?,? WHERE NOT EXISTS"));
        assertTrue(source.contains("\"Maine Coon\", \"data:image/svg+xml,%3Csvg%3E\", \"Gentle and fluffy\", \"Maine Coon\""));
        assertTrue(source.contains("\"Siberian\", \"data:image/svg+xml,%3Csvg%3E\", \"Affectionate\", \"Siberian\""));
    }
}
