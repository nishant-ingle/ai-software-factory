package dev.softwarefactory.planning;

import java.util.List;

/** Versioned artifact shared by test-authoring and implementation stages. */
public record ImplementationPlan(
        String schemaVersion,
        String appName,
        String purpose,
        List<String> sourceRequirementIds,
        List<PlannedEntity> entities,
        List<ApiOperation> apiOperations,
        List<Page> pages,
        List<AcceptanceCriterion> acceptanceCriteria,
        List<PlanAssumption> assumptions,
        List<UnsupportedRequirement> unsupportedRequirements,
        List<String> blockers,
        List<PlanDependency> dependencies) {

    public record PlannedEntity(String name, String description, List<PlannedField> fields,
            List<String> sourceRequirementIds) {}

    public record PlannedField(String name, String type, boolean optional, List<String> sourceRequirementIds) {
        public PlannedField(String name, String type, List<String> sourceRequirementIds) {
            this(name, type, false, sourceRequirementIds);
        }
    }

    public record ApiOperation(String entity, String operation, String method, String path, String description,
            List<String> sourceRequirementIds, List<String> acceptanceCriterionIds) {}

    public record Page(String name, String description, List<String> sourceRequirementIds,
            List<String> acceptanceCriterionIds) {}

    public record AcceptanceCriterion(String id, String description, List<String> sourceRequirementIds) {}

    public record PlanAssumption(String statement, List<String> sourceRequirementIds) {}

    public record UnsupportedRequirement(String requirement, String reason, boolean blocking,
            List<String> sourceRequirementIds) {}

    public record PlanDependency(String description, List<String> sourceRequirementIds) {}

    public record SourceRequirement(String id, String description) {}
}
