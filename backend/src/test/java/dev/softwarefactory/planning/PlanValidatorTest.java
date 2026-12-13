package dev.softwarefactory.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.softwarefactory.planning.ImplementationPlan.AcceptanceCriterion;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.Page;
import dev.softwarefactory.requirements.RequirementDraft;
import java.util.List;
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
}
