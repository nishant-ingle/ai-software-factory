package dev.softwarefactory.planning;

import dev.softwarefactory.planning.ImplementationPlan.AcceptanceCriterion;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.Page;
import dev.softwarefactory.planning.ImplementationPlan.PlanAssumption;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import dev.softwarefactory.planning.ImplementationPlan.UnsupportedRequirement;
import dev.softwarefactory.requirements.RequirementDraft;
import java.util.ArrayList;
import java.util.List;

final class PlanningFixtures {
    private PlanningFixtures() {}

    static RequirementDraft requirements() {
        return new RequirementDraft("Book tracker", "Track books I have read", List.of("Reader"),
                List.of(new RequirementDraft.Entity("Book", List.of(
                        new RequirementDraft.Field("title", "string"),
                        new RequirementDraft.Field("readAt", "date")))),
                List.of("Add a book", "View reading list"), List.of("Library"), "None",
                List.of(), List.of("One reader uses the app"), List.of());
    }

    static ImplementationPlan plan(RequirementDraft draft) {
        PlanValidator validator = new PlanValidator();
        List<String> allSources = validator.sourceRequirements(draft).stream().map(ImplementationPlan.SourceRequirement::id).toList();
        List<PlannedField> fields = new ArrayList<>();
        for (RequirementDraft.Field field : draft.entities().getFirst().fields()) {
            fields.add(new PlannedField(field.name(), field.type(), field.optional(),
                    List.of(PlanValidator.fieldId("Book", field.name()))));
        }
        List<AcceptanceCriterion> criteria = new ArrayList<>();
        List<ApiOperation> operations = new ArrayList<>();
        List<Page> pages = new ArrayList<>();
        for (int index = 0; index < draft.features().size(); index++) {
            String feature = draft.features().get(index);
            String id = "AC-" + (index + 1);
            String featureRef = "feature:" + feature;
            List<String> criterionSources = new ArrayList<>(List.of(featureRef, "entity:Book"));
            if (index == 1 && !draft.screens().isEmpty()) criterionSources.add("screen:" + draft.screens().getFirst());
            if (index == 0 && !draft.users().isEmpty()) criterionSources.add("user:" + draft.users().getFirst());
            criteria.add(new AcceptanceCriterion(id, "User can " + feature.toLowerCase(), criterionSources));
            operations.add(new ApiOperation("Book", feature, index == 0 ? "POST" : "GET",
                    index == 0 ? "/api/books" : "/api/books", "Handle " + feature,
                    List.of("entity:Book", featureRef), List.of(id)));
            pages.add(new Page(index == 0 ? "Book form" : "Library", "Book management screen",
                    List.of("screen:Library", "entity:Book", featureRef), List.of(id)));
        }
        String readFeature = draft.features().size() > 1 ? draft.features().get(1) : draft.features().getFirst();
        String readCriterion = draft.features().size() > 1 ? "AC-2" : "AC-1";
        operations.add(new ApiOperation("Book", "Read a book", "GET", "/api/books/{bookId}", "Read a book",
                List.of("entity:Book", "feature:" + readFeature), List.of(readCriterion)));
        operations.add(new ApiOperation("Book", "Update a book", "PUT", "/api/books/{bookId}", "Update a book",
                List.of("entity:Book", "feature:" + draft.features().getFirst()), List.of("AC-1")));
        operations.add(new ApiOperation("Book", "Delete a book", "DELETE", "/api/books/{bookId}", "Delete a book",
                List.of("entity:Book", "feature:" + draft.features().getFirst()), List.of("AC-1")));
        List<PlanAssumption> assumptions = draft.assumptions().stream()
                .map(item -> new PlanAssumption(item, List.of("assumption:" + item))).toList();
        return new ImplementationPlan("1.0", draft.appName(), draft.purpose(), allSources,
                List.of(new PlannedEntity("Book", "A book in the reading log", fields, List.of("entity:Book"))),
                operations, pages, criteria, assumptions, List.of(), List.of(), List.of());
    }

    static ImplementationPlan withUnsupported(ImplementationPlan base, String requirement, String sourceRef) {
        List<UnsupportedRequirement> unsupported = List.of(new UnsupportedRequirement(requirement,
                "The MVP has no email delivery integration.", true, List.of(sourceRef)));
        return new ImplementationPlan(base.schemaVersion(), base.appName(), base.purpose(), base.sourceRequirementIds(),
                base.entities(), base.apiOperations(), base.pages(), base.acceptanceCriteria(), base.assumptions(),
                unsupported, List.of("Email delivery is outside the current CRUD template."), base.dependencies());
    }
}
