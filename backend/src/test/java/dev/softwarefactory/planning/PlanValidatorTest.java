package dev.softwarefactory.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.softwarefactory.planning.ImplementationPlan.AcceptanceCriterion;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.Page;
import dev.softwarefactory.planning.ImplementationPlan.UnsupportedRequirement;
import dev.softwarefactory.requirements.RequirementDraft;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PlanValidatorTest {
    private final PlanValidator validator = new PlanValidator();

    @Test
    void acceptsPlanWithExactEntityFieldAndRequirementTraceability() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan plan = validator.validate(draft, PlanningFixtures.plan(draft));

        assertEquals("1.0", plan.schemaVersion());
        assertEquals(1, plan.entities().size());
        assertEquals(2, plan.acceptanceCriteria().size());
        assertFalse(validator.hasBlockingRequirements(plan));
    }

    @Test
    void acceptsReadOnlyCatalogPlanWithOnlyACollectionGetOperation() {
        RequirementDraft draft = new RequirementDraft("ManuPedia", "Find cat breeds by traits", List.of("Viewer"),
                List.of(new RequirementDraft.Entity("CatBreed", List.of(new RequirementDraft.Field("name", "string")))),
                List.of("Search cat breeds by traits", "Display the three best matching breeds"),
                List.of("Single search screen"), "None", List.of(), List.of(), List.of());
        ImplementationPlan base = PlanningFixtures.plan(draft);
        ApiOperation collectionGet = withOnlyCollectionGet(base).apiOperations().getFirst();
        ImplementationPlan readOnly = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), base.entities(), List.of(collectionGet),
                List.of(new Page("Search breeds", "Search local cat breeds by described traits.",
                        List.of("screen:Single search screen"), List.of())),
                base.acceptanceCriteria(), base.assumptions(), base.unsupportedRequirements(), base.blockers(), base.dependencies());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, readOnly);

        assertEquals(completed, validator.validate(draft, completed));
        assertEquals(1, completed.apiOperations().size());
        assertEquals("GET", completed.apiOperations().getFirst().method());
        assertFalse(completed.apiOperations().getFirst().path().contains("{"));
    }

    @Test
    void readOnlySearchPlanRejectsInventedWriteOperations() {
        RequirementDraft draft = new RequirementDraft("ManuPedia", "Find cat breeds by traits", List.of("Viewer"),
                List.of(new RequirementDraft.Entity("CatBreed", List.of(new RequirementDraft.Field("name", "string")))),
                List.of("Search cat breeds by traits", "Display the three best matching breeds"),
                List.of("Single search screen"), "None", List.of(), List.of(), List.of());
        ImplementationPlan base = PlanningFixtures.plan(draft);
        ImplementationPlan readOnlyPageWithCrud = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), base.entities(), base.apiOperations(),
                List.of(new Page("Search breeds", "Search local cat breeds by described traits.",
                        List.of("screen:Single search screen"), List.of())),
                base.acceptanceCriteria(), base.assumptions(), base.unsupportedRequirements(), base.blockers(), base.dependencies());

        PlanningException error = assertThrows(PlanningException.class,
                () -> validator.validate(draft, validator.completeSafeTraceabilityGaps(draft, readOnlyPageWithCrud)));

        assertTrue(error.getMessage().contains("must expose only one collection GET operation"));
    }

    @Test
    void rejectsUnrequestedPagesForASingleConfirmedSearchScreen() {
        RequirementDraft draft = new RequirementDraft("ManuPedia", "Self entertainment", List.of("Viewer"),
                List.of(new RequirementDraft.Entity("CatBreed", List.of(
                        new RequirementDraft.Field("name", "string"),
                        new RequirementDraft.Field("photo", "string")))),
                List.of("Search cat breeds by traits", "Display the three best matches with details and photos"),
                List.of("Single search screen"), "None", List.of(), List.of(), List.of());

        PlanningException error = assertThrows(PlanningException.class,
                () -> validator.validate(draft, PlanningFixtures.plan(draft)));

        assertTrue(error.getMessage().contains("specify one search screen"));
    }

    @Test
    void mapsTheOnlyEntityToItsSoleConfirmedSearchPage() {
        RequirementDraft draft = new RequirementDraft("ManuPedia", "Self entertainment", List.of("Viewer"),
                List.of(new RequirementDraft.Entity("CatBreed", List.of(
                        new RequirementDraft.Field("name", "string"),
                        new RequirementDraft.Field("photo", "string")))),
                List.of("Search cat breeds by traits", "Display the three best matches with details and photos"),
                List.of("Single search screen"), "None", List.of(), List.of(), List.of());
        ImplementationPlan base = withOnlyCollectionGet(PlanningFixtures.plan(draft));
        List<AcceptanceCriterion> criteria = new java.util.ArrayList<>(base.acceptanceCriteria());
        criteria.add(new AcceptanceCriterion("AC-SCREEN-1", "The single search screen shows ranked results.",
                List.of("screen:Single search screen")));
        Page searchPage = new Page("Search screen", "Search for cat breeds by their described traits.",
                List.of("screen:Single search screen"), List.of("AC-SCREEN-1"));
        ImplementationPlan unlinked = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), base.entities(), base.apiOperations(), List.of(searchPage), criteria,
                base.assumptions(), base.unsupportedRequirements(), base.blockers(), base.dependencies());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, unlinked);

        assertTrue(completed.pages().getFirst().sourceRequirementIds().contains("entity:CatBreed"));
        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void mapsTheOnlyEntityToItsSoleConfirmedSelectorPage() {
        RequirementDraft draft = new RequirementDraft("Critter Parade", "A playful figure selector", List.of("Viewer"),
                List.of(new RequirementDraft.Entity("SupportedFigure", List.of(
                        new RequirementDraft.Field("name", "string")))),
                List.of("Choose a supported figure", "Clear the selected figure"),
                List.of("Single Figure Selector screen"), "None", List.of(), List.of(), List.of());
        ImplementationPlan base = withOnlyCollectionGet(PlanningFixtures.plan(draft));
        List<AcceptanceCriterion> criteria = new java.util.ArrayList<>(base.acceptanceCriteria());
        criteria.add(new AcceptanceCriterion("AC-SELECTOR-SCREEN", "The selector shows supported figures.",
                List.of("screen:Single Figure Selector screen")));
        Page selector = new Page("Figure Selector", "Choose one supported figure.",
                List.of("screen:Single Figure Selector screen"), List.of("AC-SELECTOR-SCREEN"));
        ImplementationPlan unlinked = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), base.entities(), base.apiOperations(), List.of(selector), criteria,
                base.assumptions(), base.unsupportedRequirements(), base.blockers(), base.dependencies());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, unlinked);

        assertTrue(completed.pages().getFirst().sourceRequirementIds().contains("entity:SupportedFigure"));
        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void replacesKnownSourceRequirementUsedAsAcceptanceCriterionId() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        String screenSource = "screen:" + draft.screens().getFirst();
        ApiOperation first = valid.apiOperations().getFirst();
        List<ApiOperation> operations = new java.util.ArrayList<>(valid.apiOperations());
        operations.set(0, new ApiOperation(first.entity(), first.operation(), first.method(), first.path(), first.description(),
                first.sourceRequirementIds(), List.of(screenSource)));
        ImplementationPlan invalidLink = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), operations, valid.pages(), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());

        ImplementationPlan normalized = validator.completeSafeTraceabilityGaps(draft, invalidLink);
        ApiOperation repaired = normalized.apiOperations().getFirst();

        assertTrue(repaired.acceptanceCriterionIds().stream().allMatch(id -> id.startsWith("AC-")));
        assertTrue(normalized.acceptanceCriteria().stream().anyMatch(criterion ->
                criterion.sourceRequirementIds().contains(screenSource)));
        assertEquals(normalized, validator.validate(draft, normalized));
    }

    @Test
    void rejectsPlanWithoutEntitiesBeforeOpenApiContractGeneration() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        ImplementationPlan noEntities = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), List.of(), valid.apiOperations(), valid.pages(), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());

        PlanningException error = assertThrows(PlanningException.class, () -> validator.validate(draft, noEntities));

        assertTrue(error.getMessage().contains("must include every confirmed entity"));
        assertFalse(error.retryable());
    }

    @Test
    void completesPartialRootSourcesAndAddsCriteriaForMappedConfirmedFeatures() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        List<AcceptanceCriterion> unlinkedCriteria = valid.acceptanceCriteria().stream()
                .map(criterion -> new AcceptanceCriterion(criterion.id(), criterion.description(), List.of())).toList();
        List<ApiOperation> unlinkedOperations = valid.apiOperations().stream()
                .map(operation -> new ApiOperation(operation.entity(), operation.operation(), operation.method(), operation.path(),
                        operation.description(), operation.sourceRequirementIds(), List.of())).toList();
        List<Page> unlinkedPages = valid.pages().stream()
                .map(page -> new Page(page.name(), page.description(),
                        page.sourceRequirementIds().stream().filter(source -> !source.equals("entity:Book")).toList(), List.of())).toList();
        ImplementationPlan partial = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                List.of("app:name", "app:purpose"), valid.entities(), unlinkedOperations, unlinkedPages,
                unlinkedCriteria, valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, partial);

        assertEquals(validator.sourceRequirements(draft).stream().map(ImplementationPlan.SourceRequirement::id).toList(),
                completed.sourceRequirementIds());
        assertTrue(completed.acceptanceCriteria().stream().anyMatch(criterion ->
                criterion.sourceRequirementIds().equals(List.of("feature:Add a book"))
                        && criterion.id().startsWith("AC-TRACE-")));
        assertTrue(completed.pages().stream().anyMatch(page -> page.sourceRequirementIds().contains("entity:Book")));
    }

    @Test
    void mapsAnUnlinkedConfirmedSortFeatureToItsExistingCollectionApiAndListPage() {
        RequirementDraft draft = new RequirementDraft("Garage manager", "Track vehicles in a garage",
                List.of("Garage manager"),
                List.of(new RequirementDraft.Entity("Vehicle", List.of(
                        new RequirementDraft.Field("registrationNumber", "string")))),
                List.of("Add a vehicle", "View vehicles", "Sort vehicles by registrationNumber"),
                List.of("Vehicle list"), "None", List.of(), List.of(), List.of());
        String addFeature = "feature:Add a vehicle";
        String viewFeature = "feature:View vehicles";
        String sortFeature = "feature:Sort vehicles by registrationNumber";
        List<AcceptanceCriterion> criteria = List.of(
                new AcceptanceCriterion("AC-ADD", "A manager can add a vehicle.", List.of(addFeature, "user:Garage manager")),
                new AcceptanceCriterion("AC-VIEW", "A manager can view vehicles.",
                        List.of(viewFeature, "screen:Vehicle list", "entity:Vehicle")));
        List<ApiOperation> operations = List.of(
                new ApiOperation("Vehicle", "Create vehicle", "POST", "/api/vehicles", "Add a vehicle",
                        List.of("entity:Vehicle", addFeature), List.of("AC-ADD")),
                new ApiOperation("Vehicle", "List vehicles", "GET", "/api/vehicles", "View vehicles",
                        List.of("entity:Vehicle", viewFeature), List.of("AC-VIEW")),
                new ApiOperation("Vehicle", "Get vehicle", "GET", "/api/vehicles/{vehicleId}", "View a vehicle",
                        List.of("entity:Vehicle", viewFeature), List.of("AC-VIEW")),
                new ApiOperation("Vehicle", "Update vehicle", "PUT", "/api/vehicles/{vehicleId}", "Update a vehicle",
                        List.of("entity:Vehicle", addFeature), List.of("AC-ADD")),
                new ApiOperation("Vehicle", "Delete vehicle", "DELETE", "/api/vehicles/{vehicleId}", "Delete a vehicle",
                        List.of("entity:Vehicle", addFeature), List.of("AC-ADD")));
        List<Page> pages = List.of(
                new Page("Vehicle entry", "Form for adding a vehicle", List.of("entity:Vehicle", addFeature), List.of("AC-ADD")),
                new Page("Vehicle list", "List all vehicles", List.of("entity:Vehicle", viewFeature, "screen:Vehicle list"),
                        List.of("AC-VIEW")));
        List<ImplementationPlan.PlannedField> fields = List.of(new ImplementationPlan.PlannedField(
                "registrationNumber", "string", false, List.of(PlanValidator.fieldId("Vehicle", "registrationNumber"))));
        List<String> allSources = validator.sourceRequirements(draft).stream()
                .map(ImplementationPlan.SourceRequirement::id).toList();
        ImplementationPlan partial = new ImplementationPlan("1.0", draft.appName(), draft.purpose(), allSources,
                List.of(new ImplementationPlan.PlannedEntity("Vehicle", "A vehicle in the garage", fields,
                        List.of("entity:Vehicle"))), operations, pages, criteria, List.of(), List.of(), List.of(), List.of());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, partial);

        ApiOperation collectionRead = completed.apiOperations().stream()
                .filter(operation -> operation.method().equals("GET") && operation.path().equals("/api/vehicles"))
                .findFirst().orElseThrow();
        Page listPage = completed.pages().stream().filter(page -> page.name().equals("Vehicle list")).findFirst().orElseThrow();
        AcceptanceCriterion sortCriterion = completed.acceptanceCriteria().stream()
                .filter(criterion -> criterion.sourceRequirementIds().contains(sortFeature)).findFirst().orElseThrow();
        assertTrue(collectionRead.sourceRequirementIds().contains(sortFeature));
        assertTrue(collectionRead.acceptanceCriterionIds().contains(sortCriterion.id()));
        assertTrue(listPage.sourceRequirementIds().contains(sortFeature));
        assertTrue(listPage.acceptanceCriterionIds().contains(sortCriterion.id()));
        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void mapsAliasNamedCrudScreensToTheOnlyConfirmedEntity() {
        List<String> features = List.of("List drinks", "Add drink", "View drink details", "Edit drink", "Delete drink");
        List<String> screens = List.of("Home screen", "Drink list screen", "Add drink screen",
                "View drink details screen", "Edit drink screen");
        RequirementDraft draft = new RequirementDraft("Water Intake Tracker", "Track daily hydration", List.of(),
                List.of(new RequirementDraft.Entity("Intake", List.of(
                        new RequirementDraft.Field("amountMl", "integer"),
                        new RequirementDraft.Field("consumedAt", "datetime"),
                        new RequirementDraft.Field("note", "string", true)))),
                features, screens, "None", List.of(), List.of(), List.of());
        List<String> allSources = validator.sourceRequirements(draft).stream()
                .map(ImplementationPlan.SourceRequirement::id).toList();
        String entitySource = "entity:Intake";
        List<ImplementationPlan.PlannedField> fields = draft.entities().getFirst().fields().stream()
                .map(field -> new ImplementationPlan.PlannedField(field.name(), field.type(), field.optional(),
                        List.of(PlanValidator.fieldId("Intake", field.name())))).toList();
        List<AcceptanceCriterion> criteria = new java.util.ArrayList<>();
        List<ApiOperation> operations = new java.util.ArrayList<>();
        String[] methods = {"GET", "POST", "GET", "PUT", "DELETE"};
        String[] paths = {"/api/intakes", "/api/intakes", "/api/intakes/{id}", "/api/intakes/{id}", "/api/intakes/{id}"};
        for (int index = 0; index < features.size(); index++) {
            String featureRef = "feature:" + features.get(index);
            String criterionId = "AC-FEATURE-" + index;
            criteria.add(new AcceptanceCriterion(criterionId, "The app supports " + features.get(index),
                    List.of(entitySource, featureRef)));
            operations.add(new ApiOperation("Intake", features.get(index), methods[index], paths[index],
                    features.get(index), List.of(entitySource, featureRef), List.of(criterionId)));
        }
        List<Page> pages = screens.stream().map(screen -> new Page(screen, "Screen: " + screen,
                List.of("screen:" + screen), List.of())).toList();
        ImplementationPlan partial = new ImplementationPlan("1.0", draft.appName(), draft.purpose(), allSources,
                List.of(new ImplementationPlan.PlannedEntity("Intake", "One consumed drink", fields,
                        List.of(entitySource))), operations, pages, criteria, List.of(), List.of(), List.of(), List.of());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, partial);

        assertTrue(completed.pages().stream().filter(page -> !page.name().equals("Home screen"))
                .allMatch(page -> page.sourceRequirementIds().contains(entitySource)));
        assertFalse(completed.pages().stream().filter(page -> page.name().equals("Home screen")).findFirst()
                .orElseThrow().sourceRequirementIds().contains(entitySource));
        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void mapsCreateAndEditFormScreenAliasesToExistingCrudPages() {
        RequirementDraft draft = new RequirementDraft("Garage Manager", "Manage garage vehicles", List.of(),
                List.of(new RequirementDraft.Entity("Vehicle", List.of())), List.of(),
                List.of("Home screen", "Add Vehicle screen", "Edit Vehicle screen",
                        "Create Vehicle Form", "Edit Vehicle Form"), "None", List.of(), List.of(), List.of());
        List<String> allSources = validator.sourceRequirements(draft).stream()
                .map(ImplementationPlan.SourceRequirement::id).toList();
        ImplementationPlan partial = new ImplementationPlan("1.0", draft.appName(), draft.purpose(), allSources,
                List.of(new ImplementationPlan.PlannedEntity("Vehicle", "A garage vehicle", List.of(),
                        List.of("entity:Vehicle"))), List.of(),
                List.of(new Page("Add Vehicle screen", "Add a vehicle", List.of("screen:Add Vehicle screen"), List.of()),
                        new Page("Edit Vehicle screen", "Edit a vehicle", List.of("screen:Edit Vehicle screen"), List.of())),
                List.of(), List.of(), List.of(), List.of(), List.of());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, partial);

        assertTrue(completed.pages().stream().anyMatch(page -> page.name().equals("Add Vehicle screen")
                && page.sourceRequirementIds().contains("screen:Create Vehicle Form")));
        assertTrue(completed.pages().stream().anyMatch(page -> page.name().equals("Edit Vehicle screen")
                && page.sourceRequirementIds().contains("screen:Edit Vehicle Form")));
        assertTrue(completed.acceptanceCriteria().stream().anyMatch(criterion ->
                criterion.sourceRequirementIds().contains("screen:Create Vehicle Form")));
    }

    @Test
    void mapsTheOnlyEntityToTheOnlyPlannedPageWhenNoScreensWereConfirmed() {
        RequirementDraft draft = new RequirementDraft("Reading Shelf", "Track personal books", List.of(),
                List.of(new RequirementDraft.Entity("Book", List.of(new RequirementDraft.Field("title", "string")))),
                List.of(), List.of(), "None", List.of(), List.of(), List.of());
        List<String> allSources = validator.sourceRequirements(draft).stream()
                .map(ImplementationPlan.SourceRequirement::id).toList();
        String entitySource = "entity:Book";
        List<ApiOperation> operations = List.of(
                new ApiOperation("Book", "list", "GET", "/api/books", "List books", List.of(entitySource), List.of()),
                new ApiOperation("Book", "create", "POST", "/api/books", "Add a book", List.of(entitySource), List.of()),
                new ApiOperation("Book", "get", "GET", "/api/books/{id}", "View a book", List.of(entitySource), List.of()),
                new ApiOperation("Book", "update", "PUT", "/api/books/{id}", "Edit a book", List.of(entitySource), List.of()),
                new ApiOperation("Book", "delete", "DELETE", "/api/books/{id}", "Delete a book", List.of(entitySource), List.of()));
        ImplementationPlan partial = new ImplementationPlan("1.0", draft.appName(), draft.purpose(), allSources,
                List.of(new ImplementationPlan.PlannedEntity("Book", "A saved book",
                        List.of(new ImplementationPlan.PlannedField("title", "string", false,
                                List.of(PlanValidator.fieldId("Book", "title")))), List.of(entitySource))),
                operations, List.of(new Page("Home", "The application home page", List.of(), List.of())),
                List.of(new AcceptanceCriterion("AC-BOOK", "A reader can manage books", List.of(entitySource))),
                List.of(), List.of(), List.of(), List.of());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, partial);

        assertTrue(completed.pages().getFirst().sourceRequirementIds().contains(entitySource));
        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void mapsSingleEntityToGenericPagesWhenNoScreensWereConfirmed() {
        RequirementDraft baseDraft = PlanningFixtures.requirements();
        RequirementDraft draft = new RequirementDraft(baseDraft.appName(), baseDraft.purpose(), baseDraft.users(),
                baseDraft.entities(), baseDraft.features(), List.of(), baseDraft.authentication(),
                baseDraft.constraints(), baseDraft.assumptions(), baseDraft.openQuestions());
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        List<Page> genericPages = List.of(
                new Page("Overview", "The application overview", List.of("app:purpose"), List.of()),
                new Page("Record editor", "A simple form", List.of("app:purpose"), List.of()));
        ImplementationPlan partial = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), valid.apiOperations(), genericPages,
                valid.acceptanceCriteria(), valid.assumptions(), valid.unsupportedRequirements(),
                valid.blockers(), valid.dependencies());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, partial);

        assertTrue(completed.pages().stream().allMatch(page -> page.sourceRequirementIds().contains("entity:Book")));
        assertTrue(completed.acceptanceCriteria().stream().anyMatch(criterion ->
                criterion.sourceRequirementIds().contains("entity:Book")));
        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void createsDefaultCrudPagesWhenPlannerOmitsPagesAndNoScreensWereConfirmed() {
        RequirementDraft baseDraft = PlanningFixtures.requirements();
        RequirementDraft draft = new RequirementDraft(baseDraft.appName(), baseDraft.purpose(), baseDraft.users(),
                baseDraft.entities(), baseDraft.features(), List.of(), baseDraft.authentication(),
                baseDraft.constraints(), baseDraft.assumptions(), baseDraft.openQuestions());
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        ImplementationPlan missingPages = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), valid.apiOperations(), List.of(), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, missingPages);

        assertEquals(5, completed.pages().size());
        assertTrue(completed.pages().stream().allMatch(page -> page.sourceRequirementIds().contains("entity:Book")));
        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void removesUnconfirmedQueryAndFragmentSuffixesFromCrudPaths() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        List<ApiOperation> operations = new java.util.ArrayList<>(valid.apiOperations());
        ApiOperation first = operations.getFirst();
        operations.set(0, new ApiOperation(first.entity(), first.operation(), first.method(),
                first.path() + "?limit=20#results", first.description(), first.sourceRequirementIds(), first.acceptanceCriterionIds()));
        ImplementationPlan withUrlSuffix = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), operations, valid.pages(), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());

        ImplementationPlan normalized = validator.completeSafeTraceabilityGaps(draft, withUrlSuffix);

        assertEquals(first.path(), normalized.apiOperations().getFirst().path());
        assertEquals(normalized, validator.validate(draft, normalized));
    }

    @Test
    void repairsUnsafeCrudPathsFromTheConfirmedEntityAndOperationShape() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        List<ApiOperation> unsafeOperations = valid.apiOperations().stream().map(operation -> {
            boolean item = Set.of("PUT", "DELETE").contains(operation.method())
                    || "GET".equals(operation.method()) && operation.path().contains("{");
            return new ApiOperation(operation.entity(), operation.operation(), operation.method(),
                    item ? "/books/{bookId}" : "/books", operation.description(),
                    operation.sourceRequirementIds(), operation.acceptanceCriterionIds());
        }).toList();
        ImplementationPlan unsafePlan = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), unsafeOperations, valid.pages(), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());

        ImplementationPlan repaired = validator.completeSafeTraceabilityGaps(draft, unsafePlan);

        assertTrue(repaired.apiOperations().stream().filter(operation -> "GET".equals(operation.method())
                && operation.operation().toLowerCase().contains("list"))
                .allMatch(operation -> operation.path().equals("/api/books")));
        assertTrue(repaired.apiOperations().stream().filter(operation -> Set.of("PUT", "DELETE").contains(operation.method())
                || "GET".equals(operation.method()) && operation.path().contains("{"))
                .allMatch(operation -> operation.path().equals("/api/books/{identifier}")));
        assertEquals(repaired, validator.validate(draft, repaired));
    }

    @Test
    void createsCriteriaForConfirmedUsersAndSupportedConstraintsWhenThePlannerOmitsThem() {
        RequirementDraft baseDraft = PlanningFixtures.requirements();
        RequirementDraft draft = new RequirementDraft(baseDraft.appName(), baseDraft.purpose(), baseDraft.users(),
                baseDraft.entities(), baseDraft.features(), baseDraft.screens(), baseDraft.authentication(),
                List.of("Use a local database"), baseDraft.assumptions(), baseDraft.openQuestions());
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        List<AcceptanceCriterion> missingRefs = valid.acceptanceCriteria().stream()
                .map(criterion -> new AcceptanceCriterion(criterion.id(), criterion.description(),
                        criterion.sourceRequirementIds().stream()
                                .filter(source -> !source.equals("user:Reader") && !source.equals("constraint:Use a local database"))
                                .toList())).toList();
        ImplementationPlan partial = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), valid.apiOperations(), valid.pages(), missingRefs,
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, partial);

        assertTrue(completed.acceptanceCriteria().stream().anyMatch(criterion ->
                criterion.sourceRequirementIds().equals(List.of("user:Reader"))));
        assertTrue(completed.acceptanceCriteria().stream().anyMatch(criterion ->
                criterion.sourceRequirementIds().equals(List.of("constraint:Use a local database"))));
        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void treatsExplicitlyExcludedUnsupportedCapabilitiesAsSupportedNegativeConstraints() {
        RequirementDraft baseDraft = PlanningFixtures.requirements();
        RequirementDraft draft = new RequirementDraft(baseDraft.appName(), baseDraft.purpose(), baseDraft.users(),
                baseDraft.entities(), baseDraft.features(), baseDraft.screens(), "None",
                List.of("No login required", "No external integrations", "No scheduled jobs",
                        "No reminders, external integrations, or scheduled jobs"),
                baseDraft.assumptions(), baseDraft.openQuestions());
        ImplementationPlan plan = PlanningFixtures.plan(draft);

        ImplementationPlan completed = validator.completeSafeTraceabilityGaps(draft, plan);

        assertEquals(completed, validator.validate(draft, completed));
    }

    @Test
    void doesNotTreatNegativeAuthenticationTextAsAnAuthenticationRequirement() {
        for (String authentication : List.of("No login required", "No authentication required",
                "Login is not required", "Sign-in not needed", "Not required.", "None required as it’s for a single user.")) {
            RequirementDraft baseDraft = PlanningFixtures.requirements();
            RequirementDraft draft = new RequirementDraft(baseDraft.appName(), baseDraft.purpose(), baseDraft.users(),
                    baseDraft.entities(), baseDraft.features(), baseDraft.screens(), authentication,
                    baseDraft.constraints(), baseDraft.assumptions(), baseDraft.openQuestions());

            assertFalse(validator.sourceRequirements(draft).stream()
                    .anyMatch(requirement -> requirement.id().equals("authentication")), authentication);
            ImplementationPlan plan = validator.completeSafeTraceabilityGaps(draft, PlanningFixtures.plan(draft));
            assertEquals(plan, validator.validate(draft, plan), authentication);
        }
    }

    @Test
    void treatsPositiveAuthenticationAsARequirementThatMustBeHandled() {
        RequirementDraft baseDraft = PlanningFixtures.requirements();
        RequirementDraft draft = new RequirementDraft(baseDraft.appName(), baseDraft.purpose(), baseDraft.users(),
                baseDraft.entities(), baseDraft.features(), baseDraft.screens(), "Email and password login",
                baseDraft.constraints(), baseDraft.assumptions(), baseDraft.openQuestions());
        ImplementationPlan plan = PlanningFixtures.plan(draft);

        assertTrue(validator.sourceRequirements(draft).stream()
                .anyMatch(requirement -> requirement.id().equals("authentication")));
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, plan))
                .getMessage().toLowerCase().contains("authentication"));
    }

    @Test
    void repairsMissingUnsupportedSourceLinksAndDropsReportsForNegatedNeeds() {
        RequirementDraft baseDraft = PlanningFixtures.requirements();
        RequirementDraft positive = new RequirementDraft(baseDraft.appName(), baseDraft.purpose(), baseDraft.users(),
                baseDraft.entities(), baseDraft.features(), baseDraft.screens(), "Email and password login",
                baseDraft.constraints(), baseDraft.assumptions(), baseDraft.openQuestions());
        ImplementationPlan valid = PlanningFixtures.plan(positive);
        ImplementationPlan missingLink = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), valid.apiOperations(), valid.pages(), valid.acceptanceCriteria(),
                valid.assumptions(), List.of(new UnsupportedRequirement("Authentication", "Not supported by the MVP.", false, List.of())),
                valid.blockers(), valid.dependencies());

        ImplementationPlan repaired = validator.completeSafeTraceabilityGaps(positive, missingLink);

        assertEquals(List.of("authentication"), repaired.unsupportedRequirements().getFirst().sourceRequirementIds());
        assertEquals(repaired, validator.validate(positive, repaired));

        RequirementDraft negative = new RequirementDraft(baseDraft.appName(), baseDraft.purpose(), baseDraft.users(),
                baseDraft.entities(), baseDraft.features(), baseDraft.screens(), "None",
                List.of("No login, external models, downloaded images, external services, or network calls."),
                baseDraft.assumptions(), baseDraft.openQuestions());
        ImplementationPlan negativeBase = PlanningFixtures.plan(negative);
        ImplementationPlan invented = new ImplementationPlan(negativeBase.schemaVersion(), negativeBase.appName(), negativeBase.purpose(),
                negativeBase.sourceRequirementIds(), negativeBase.entities(), negativeBase.apiOperations(), negativeBase.pages(),
                negativeBase.acceptanceCriteria(), negativeBase.assumptions(),
                List.of(new UnsupportedRequirement("No login, external models, downloaded images, external services, or network calls.",
                        "These capabilities are not supported.", true,
                        List.of("constraint:No login, external models, downloaded images, external services, or network calls."))),
                List.of("No login, external models, downloaded images, external services, or network calls."), negativeBase.dependencies());

        ImplementationPlan cleaned = validator.completeSafeTraceabilityGaps(negative, invented);

        assertTrue(cleaned.unsupportedRequirements().isEmpty());
        assertTrue(cleaned.blockers().isEmpty());
        assertEquals(cleaned, validator.validate(negative, cleaned));
    }

    @Test
    void rejectsPlansThatCannotRunThroughTheSupportedCrudTemplate() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        ImplementationPlan missingDelete = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), valid.apiOperations().subList(0, valid.apiOperations().size() - 1),
                valid.pages(), valid.acceptanceCriteria(), valid.assumptions(), valid.unsupportedRequirements(),
                valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, missingDelete))
                .getMessage().contains("must define collection GET/POST and item GET/PUT/DELETE"));

        List<ApiOperation> invalidRoute = new java.util.ArrayList<>(valid.apiOperations());
        ApiOperation first = invalidRoute.getFirst();
        invalidRoute.set(0, new ApiOperation(first.entity(), first.operation(), first.method(), "/api/books?limit=5",
                first.description(), first.sourceRequirementIds(), first.acceptanceCriterionIds()));
        ImplementationPlan queryInPath = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), invalidRoute, valid.pages(), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, queryInPath))
                .getMessage().contains("without query or fragment data"));

        List<ApiOperation> patchUpdate = new java.util.ArrayList<>(valid.apiOperations());
        ApiOperation update = patchUpdate.get(3);
        patchUpdate.set(3, new ApiOperation(update.entity(), update.operation(), "PATCH", update.path(),
                update.description(), update.sourceRequirementIds(), update.acceptanceCriterionIds()));
        ImplementationPlan patchRoute = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), patchUpdate, valid.pages(), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, patchRoute))
                .getMessage().contains("uses unsupported HTTP method 'PATCH'"));
    }

    @Test
    void preservesConfirmedPurposeAndExactFieldNamesAndTypes() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        ImplementationPlan changedAppName = new ImplementationPlan(valid.schemaVersion(), "Books", valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), valid.apiOperations(), valid.pages(),
                valid.acceptanceCriteria(), valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, changedAppName))
                .getMessage().contains("appName must match"));
        ImplementationPlan changedPurpose = new ImplementationPlan(valid.schemaVersion(), valid.appName(),
                "A different purpose", valid.sourceRequirementIds(), valid.entities(), valid.apiOperations(), valid.pages(),
                valid.acceptanceCriteria(), valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, changedPurpose))
                .getMessage().contains("purpose must match"));

        var entity = valid.entities().getFirst();
        var changedField = new ImplementationPlan.PlannedField("Title", "string",
                List.of(PlanValidator.fieldId("Book", "title")));
        var changedEntity = new ImplementationPlan.PlannedEntity(entity.name(), entity.description(),
                List.of(changedField, entity.fields().get(1)), entity.sourceRequirementIds());
        ImplementationPlan changedFieldName = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), List.of(changedEntity), valid.apiOperations(), valid.pages(),
                valid.acceptanceCriteria(), valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, changedFieldName))
                .getMessage().contains("changed the confirmed name"));

        var changedFieldType = new ImplementationPlan.PlannedField("title", "text",
                List.of(PlanValidator.fieldId("Book", "title")));
        var changedTypeEntity = new ImplementationPlan.PlannedEntity(entity.name(), entity.description(),
                List.of(changedFieldType, entity.fields().get(1)), entity.sourceRequirementIds());
        ImplementationPlan changedType = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), List.of(changedTypeEntity), valid.apiOperations(), valid.pages(),
                valid.acceptanceCriteria(), valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, changedType))
                .getMessage().contains("changed the confirmed type"));
    }

    @Test
    void rejectsMissingOrInventedEntitiesAndFields() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        ImplementationPlan noEntities = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), List.of(), valid.apiOperations(), valid.pages(), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        PlanningException missing = assertThrows(PlanningException.class, () -> validator.validate(draft, noEntities));
        assertTrue(missing.getMessage().contains("include every confirmed entity"));

        var entity = valid.entities().getFirst();
        var extraFieldEntity = new ImplementationPlan.PlannedEntity(entity.name(), entity.description(),
                List.of(entity.fields().getFirst(), entity.fields().get(1), new ImplementationPlan.PlannedField("secret", "string",
                        List.of("entity:Book"))), entity.sourceRequirementIds());
        ImplementationPlan withExtraField = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), List.of(extraFieldEntity), valid.apiOperations(), valid.pages(),
                valid.acceptanceCriteria(), valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, withExtraField))
                .getMessage().contains("must match the confirmed fields exactly"));
    }

    @Test
    void rejectsUnmappedFeaturesAndNewAssumptions() {
        RequirementDraft draft = PlanningFixtures.requirements();
        ImplementationPlan valid = PlanningFixtures.plan(draft);
        List<ApiOperation> noFeatureMapping = List.of(new ApiOperation("Book", "Add a book", "POST", "/api/books",
                "Add book", List.of("entity:Book", "feature:Add a book"), List.of("AC-1")));
        ImplementationPlan missingMapping = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), noFeatureMapping, List.of(valid.pages().getFirst()), valid.acceptanceCriteria(),
                valid.assumptions(), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, missingMapping))
                .getMessage().contains("View reading list"));

        var invented = new ImplementationPlan.PlanAssumption("All books are public", List.of("assumption:All books are public"));
        ImplementationPlan newAssumption = new ImplementationPlan(valid.schemaVersion(), valid.appName(), valid.purpose(),
                valid.sourceRequirementIds(), valid.entities(), valid.apiOperations(), valid.pages(), valid.acceptanceCriteria(),
                List.of(invented), valid.unsupportedRequirements(), valid.blockers(), valid.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, newAssumption))
                .getMessage().contains("unknown source requirement"));
    }

    @Test
    void requiresKnownUnsupportedRequirementsToBeReportedAsBlockers() {
        RequirementDraft draft = new RequirementDraft("Book tracker", "Track books I have read", List.of("Reader"),
                List.of(new RequirementDraft.Entity("Book", List.of(new RequirementDraft.Field("title", "string")))),
                List.of("Send email notifications", "Add a book"), List.of("Library"), "None", List.of(),
                List.of("One reader uses the app"), List.of());
        ImplementationPlan base = PlanningFixtures.plan(draft);
        ImplementationPlan omitted = new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(),
                base.sourceRequirementIds(), base.entities(), base.apiOperations(), base.pages(), base.acceptanceCriteria(),
                base.assumptions(), List.of(), List.of(), base.dependencies());
        assertTrue(assertThrows(PlanningException.class, () -> validator.validate(draft, omitted))
                .getMessage().contains("Unsupported confirmed requirement was not reported"));

        ImplementationPlan blocked = validator.validate(draft,
                PlanningFixtures.withUnsupported(base, "Send email notifications", "feature:Send email notifications"));
        assertTrue(validator.hasBlockingRequirements(blocked));
    }

    @Test
    void rejectsUnresolvedQuestionsInTheConfirmedSnapshot() {
        RequirementDraft draft = new RequirementDraft("Book tracker", "Track books", List.of(), List.of(), List.of(),
                List.of(), "None", List.of(), List.of(), List.of("Who can use this app?"));
        assertTrue(assertThrows(PlanningException.class, () -> validator.sourceRequirements(draft))
                .getMessage().contains("open questions"));
    }

    @Test
    void reportsUnsupportedConfirmedScalarTypeBeforeGeneratingAPlan() {
        RequirementDraft draft = new RequirementDraft("Water tracker", "Track intake", List.of(),
                List.of(new RequirementDraft.Entity("GlassCount", List.of(
                        new RequirementDraft.Field("amount", "money-ish")))), List.of(), List.of(), "None",
                List.of(), List.of(), List.of());

        PlanningException error = assertThrows(PlanningException.class, () -> validator.sourceRequirements(draft));

        assertTrue(error.getMessage().contains("GlassCount.amount"));
        assertTrue(error.getMessage().contains("unsupported type 'money-ish'"));
        assertTrue(error.getMessage().contains("Use string, integer, long, number, boolean, date, datetime, or uuid"));
    }

    private ImplementationPlan withOnlyCollectionGet(ImplementationPlan plan) {
        ApiOperation collectionGet = plan.apiOperations().stream()
                .filter(operation -> "GET".equals(operation.method()) && !operation.path().contains("{"))
                .findFirst().orElseThrow();
        java.util.LinkedHashSet<String> sources = new java.util.LinkedHashSet<>(collectionGet.sourceRequirementIds());
        plan.apiOperations().stream().flatMap(operation -> operation.sourceRequirementIds().stream())
                .filter(source -> source.startsWith("feature:")).forEach(sources::add);
        List<String> criterionIds = plan.acceptanceCriteria().stream().map(AcceptanceCriterion::id).toList();
        collectionGet = new ApiOperation(collectionGet.entity(), collectionGet.operation(), collectionGet.method(),
                collectionGet.path(), collectionGet.description(), List.copyOf(sources), criterionIds);
        return new ImplementationPlan(plan.schemaVersion(), plan.appName(), plan.purpose(), plan.sourceRequirementIds(),
                plan.entities(), List.of(collectionGet), plan.pages(), plan.acceptanceCriteria(), plan.assumptions(),
                plan.unsupportedRequirements(), plan.blockers(), plan.dependencies());
    }
}
