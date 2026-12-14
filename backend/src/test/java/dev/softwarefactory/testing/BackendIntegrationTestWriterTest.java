package dev.softwarefactory.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ImplementationPlan;
import java.util.List;
import org.junit.jupiter.api.Test;

class BackendIntegrationTestWriterTest {
    @Test
    void derivesCriterionLinksFromPlanSourcesWhenOperationLinksAreOmitted() throws Exception {
        ImplementationPlan plan = new ImplementationPlan("1.0", "ManuPedia", "Find cat breeds", List.of(),
                List.of(new ImplementationPlan.PlannedEntity("CatBreed", "A cat breed",
                        List.of(new ImplementationPlan.PlannedField("name", "string", List.of("field:CatBreed.name")),
                                new ImplementationPlan.PlannedField("photo", "string", List.of("field:CatBreed.photo")),
                                new ImplementationPlan.PlannedField("behavior", "string", List.of("field:CatBreed.behavior")),
                                new ImplementationPlan.PlannedField("habitat", "string", List.of("field:CatBreed.habitat")),
                                new ImplementationPlan.PlannedField("diet", "string", List.of("field:CatBreed.diet")),
                                new ImplementationPlan.PlannedField("nature", "string", List.of("field:CatBreed.nature")),
                                new ImplementationPlan.PlannedField("size", "string", List.of("field:CatBreed.size")),
                                new ImplementationPlan.PlannedField("speciality", "string", List.of("field:CatBreed.speciality"))),
                        List.of("entity:CatBreed"))),
                List.of(new ImplementationPlan.ApiOperation("CatBreed", "List local breeds", "GET", "/api/cat-breeds",
                        "List locally loaded cat breeds", List.of("feature:Search", "entity:CatBreed"), List.of())),
                List.of(new ImplementationPlan.Page("Search", "Search local cat breeds by traits", List.of("screen:Search"), List.of("AC-SEARCH"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-SEARCH", "Search locally loaded cat breeds; keep 50 to 100 complete records",
                        List.of("feature:Search", "screen:Search"))),
                List.of(), List.of(), List.of(), List.of());

        var test = new BackendIntegrationTestWriter(new ObjectMapper()).create(plan).getFirst();

        assertEquals(List.of("AC-SEARCH"), test.criterionIds());
        assertEquals(List.of(new TestAuthoringManifest.ApiCheck("GET", "/api/cat-breeds")), test.apiChecks());
        assertTrue(test.contents().contains("collection0.isArray()"));
        assertTrue(test.contents().contains("cat catalog must contain between 50 and 100 locally loaded breeds"));
        assertTrue(test.contents().contains("breed.hasNonNull(\"name\")"));
        assertTrue(test.contents().contains("breed.hasNonNull(\"photo\")"));
        assertTrue(!test.contents().contains("HttpMethod.POST"));
    }

    @Test
    void selectorContractTestsUseOnlyConfirmedFigureValues() throws Exception {
        ImplementationPlan plan = new ImplementationPlan("1.0", "Critter Parade", "Select a figure", List.of(),
                List.of(new ImplementationPlan.PlannedEntity("SupportedFigure", "A supported figure",
                        List.of(new ImplementationPlan.PlannedField("name", "string", List.of("entity:SupportedFigure.name"))),
                        List.of("entity:SupportedFigure"))),
                List.of(new ImplementationPlan.ApiOperation("SupportedFigure", "List supported figures", "GET",
                        "/api/supported-figures", "List supported figures", List.of("feature:Selector"), List.of("AC-SELECT"))),
                List.of(new ImplementationPlan.Page("Figure Selector", "A 3D figure selector", List.of("screen:Selector"), List.of("AC-SELECT"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-SELECT",
                        "Selecting Horse, Dog, and Cat starts an animation", List.of("feature:Selector"))),
                List.of(), List.of(), List.of(), List.of());

        var test = new BackendIntegrationTestWriter(new ObjectMapper()).create(plan).getFirst();

        assertEquals(List.of(new TestAuthoringManifest.ApiCheck("GET", "/api/supported-figures")), test.apiChecks());
        assertTrue(test.contents().contains("Horse"));
        assertTrue(test.contents().contains("Dog"));
        assertTrue(test.contents().contains("Set.of(\"Horse\", \"Dog\", \"Cat\")"));
        assertTrue(test.contents().contains("preloaded selector values must match confirmed options"));
    }

    @Test
    void retainsEveryRouteForAStandardCrudPlan() throws Exception {
        ImplementationPlan plan = new ImplementationPlan("1.0", "Reading Shelf", "Manage personal books", List.of(),
                List.of(new ImplementationPlan.PlannedEntity("Book", "A book record",
                        List.of(new ImplementationPlan.PlannedField("title", "string", List.of("field:Book.title"))),
                        List.of("entity:Book"))),
                crudOperations("Book", "/api/books"),
                List.of(new ImplementationPlan.Page("Books", "One page with a list and add/edit form.", List.of("screen:Books"), List.of("AC-SEARCH"))),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-SEARCH", "List, add, edit, and delete books",
                        List.of("feature:Manage books"))),
                List.of(), List.of(), List.of(), List.of());

        var test = new BackendIntegrationTestWriter(new ObjectMapper()).create(plan).getFirst();

        assertEquals(5, test.apiChecks().size());
        assertTrue(test.contents().contains("HttpMethod.POST"));
        assertTrue(test.contents().contains("HttpMethod.PUT"));
        assertTrue(test.contents().contains("HttpMethod.DELETE"));
    }

    private static List<ImplementationPlan.ApiOperation> crudOperations(String entity, String collection) {
        String item = collection + "/{identifier}";
        return List.of(
                new ImplementationPlan.ApiOperation(entity, "List", "GET", collection, "List records", List.of(), List.of("AC-SEARCH")),
                new ImplementationPlan.ApiOperation(entity, "Create", "POST", collection, "Create record", List.of(), List.of("AC-SEARCH")),
                new ImplementationPlan.ApiOperation(entity, "Get", "GET", item, "Get record", List.of(), List.of("AC-SEARCH")),
                new ImplementationPlan.ApiOperation(entity, "Update", "PUT", item, "Update record", List.of(), List.of("AC-SEARCH")),
                new ImplementationPlan.ApiOperation(entity, "Delete", "DELETE", item, "Delete record", List.of(), List.of("AC-SEARCH")));
    }
}
