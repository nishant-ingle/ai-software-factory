package dev.softwarefactory.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.AcceptanceCriterion;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BackendCatalogSeedDataTest {
    private static final List<PlannedField> CAT_FIELDS = List.of("name", "photo", "behavior", "habitat", "diet", "nature", "size", "speciality")
            .stream().map(name -> new PlannedField(name, "string", List.of("field:CatBreed." + name))).toList();

    @Test
    void preloadsFiftyCompleteCatRecordsWithLocalImagesAndKnownSearchMatches() {
        PlannedEntity entity = new PlannedEntity("CatBreed", "Entity representing cat breeds.", CAT_FIELDS,
                List.of("entity:CatBreed"));
        ImplementationPlan plan = plan(entity, "A local catalog of 50 to 100 CatBreed records is preloaded before the user opens the app.");

        List<Map<String, String>> records = new BackendCatalogSeedData().forEntity(plan, entity);

        assertEquals(50, records.size());
        assertEquals(50, records.stream().map(row -> row.get("name")).distinct().count());
        assertTrue(records.stream().allMatch(row -> CAT_FIELDS.stream().allMatch(field -> {
            String value = row.get(field.name());
            return value != null && !value.isBlank();
        })));
        assertTrue(records.stream().allMatch(row -> row.get("photo").startsWith("data:image/svg+xml,")
                && row.get("photo").length() <= 255));
        for (String breed : List.of("Maine Coon", "Norwegian Forest", "Siberian")) {
            Map<String, String> row = records.stream().filter(record -> breed.equals(record.get("name"))).findFirst().orElseThrow();
            String searchText = String.join(" ", row.values()).toLowerCase(java.util.Locale.ROOT);
            assertTrue(searchText.contains("fluffy"));
            assertTrue(searchText.contains("gentle"));
            assertTrue(searchText.contains("affectionate"));
            assertTrue(searchText.contains("family companion"));
        }
    }

    @Test
    void doesNotSeedAnUnconfirmedCatCatalog() {
        PlannedEntity entity = new PlannedEntity("CatBreed", "Entity representing cat breeds.", CAT_FIELDS,
                List.of("entity:CatBreed"));
        ImplementationPlan plan = plan(entity, "A local cat breed catalog is not required.");

        assertTrue(new BackendCatalogSeedData().forEntity(plan, entity).isEmpty());
    }

    private ImplementationPlan plan(PlannedEntity entity, String requirement) {
        return new ImplementationPlan("1.0", "ManuPedia", "Funny self-entertainment", List.of(), List.of(entity),
                List.of(), List.of(), List.of(new AcceptanceCriterion("AC-CATALOG", requirement, List.of("constraint:catalog"))),
                List.of(), List.of(), List.of(), List.of());
    }
}
