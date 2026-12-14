package dev.softwarefactory.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ImplementationPlan;
import java.util.List;
import org.junit.jupiter.api.Test;

class BackendIntegrationTestWriterTest {
    @Test
    void derivesCriterionLinksFromPlanSourcesWhenOperationLinksAreOmitted() throws Exception {
        ImplementationPlan plan = new ImplementationPlan("1.0", "ManuPedia", "Find cat breeds", List.of(),
                List.of(new ImplementationPlan.PlannedEntity("CatBreed", "A cat breed",
                        List.of(new ImplementationPlan.PlannedField("name", "string", List.of("field:CatBreed.name"))),
                        List.of("entity:CatBreed"))),
                List.of(new ImplementationPlan.ApiOperation("CatBreed", "List", "GET", "/api/cat-breeds",
                        "List locally loaded cat breeds", List.of("feature:Search", "entity:CatBreed"), List.of())),
                List.of(new ImplementationPlan.Page("Search", "Search local breeds", List.of("screen:Search"), List.of("AC-SEARCH"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-SEARCH", "Search locally loaded breeds",
                        List.of("feature:Search", "screen:Search"))),
                List.of(), List.of(), List.of(), List.of());

        var test = new BackendIntegrationTestWriter(new ObjectMapper()).create(plan).getFirst();

        assertEquals(List.of("AC-SEARCH"), test.criterionIds());
    }
}
