package dev.softwarefactory.planning;

import dev.softwarefactory.planning.ImplementationPlan.AcceptanceCriterion;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.Page;
import dev.softwarefactory.planning.ImplementationPlan.PlanAssumption;
import dev.softwarefactory.planning.ImplementationPlan.PlanDependency;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import dev.softwarefactory.planning.ImplementationPlan.SourceRequirement;
import dev.softwarefactory.planning.ImplementationPlan.UnsupportedRequirement;
import dev.softwarefactory.requirements.RequirementDraft;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class PlanValidator {
    private static final Set<String> CRUD_OPERATIONS = Set.of("list", "get", "create", "update", "delete");
    private static final Pattern API_SEGMENT = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._~-]*");
    private static final Pattern API_PARAMETER = Pattern.compile("\\{[A-Za-z][A-Za-z0-9_]*}");
    private static final Pattern UNSUPPORTED_PATTERN = Pattern.compile(
            "(?i)\\b(payment|payments|checkout|stripe|paypal|subscription|oauth|single sign-on|sso|login|sign in|role-based|permissions?|websocket|real[- ]time|file uploads?|send (?:email|sms)|email notifications?|push notifications?|third-party integration|external integration|background jobs?|scheduled jobs?|multi-tenant|mobile app(?:lication)?)\\b");

    public List<SourceRequirement> sourceRequirements(RequirementDraft draft) {
        require(draft != null, "The confirmed requirements snapshot is missing.");
        require(draft.openQuestions().isEmpty(), "The confirmed requirements still contain open questions.");
        LinkedHashMap<String, String> sources = new LinkedHashMap<>();
        add(sources, "app:name", draft.appName());
        add(sources, "app:purpose", draft.purpose());
        for (String user : draft.users()) add(sources, "user:" + user, "User: " + user);
        for (RequirementDraft.Entity entity : draft.entities()) {
            require(entity != null && nonblank(entity.name()), "Every confirmed entity must have a name.");
            String entityId = "entity:" + entity.name();
            add(sources, entityId, "Entity: " + entity.name());
            for (RequirementDraft.Field field : safe(entity.fields())) {
                require(field != null && nonblank(field.name()) && nonblank(field.type()),
                        "Every field in entity '" + entity.name() + "' must have a name and type.");
                add(sources, fieldId(entity.name(), field.name()),
                        "Field " + entity.name() + "." + field.name() + " (" + field.type() + ")");
            }
        }
        for (String feature : draft.features()) add(sources, "feature:" + feature, "Feature: " + feature);
        for (String screen : draft.screens()) add(sources, "screen:" + screen, "Screen: " + screen);
        if (hasAuthenticationRequirement(draft.authentication())) add(sources, "authentication", "Authentication: " + draft.authentication());
        for (String constraint : draft.constraints()) add(sources, "constraint:" + constraint, "Constraint: " + constraint);
        for (String assumption : draft.assumptions()) add(sources, "assumption:" + assumption, "Confirmed assumption: " + assumption);
        return sources.entrySet().stream().map(entry -> new SourceRequirement(entry.getKey(), entry.getValue())).toList();
    }

    public ImplementationPlan validate(RequirementDraft draft, ImplementationPlan plan) {
        List<SourceRequirement> sourceRequirements = sourceRequirements(draft);
        require(plan != null, "Planner returned no plan.");
        require(nonblank(draft.appName()), "The confirmed app name is required for planning.");
        require(nonblank(draft.purpose()), "The confirmed app purpose is required for planning.");
        require("1.0".equals(plan.schemaVersion()), "Plan schemaVersion must be '1.0'.");
        require(nonblank(plan.appName()), "Plan appName is required.");
        require(plan.appName().equals(draft.appName()), "Plan appName must match the confirmed app name exactly.");
        require(nonblank(plan.purpose()), "Plan purpose is required.");
        require(plan.purpose().equals(draft.purpose()), "Plan purpose must match the confirmed purpose exactly.");

        Set<String> expectedSources = sourceRequirements.stream().map(SourceRequirement::id).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Set<String> planSources = distinctSet(plan.sourceRequirementIds(), "sourceRequirementIds");
        require(planSources.equals(expectedSources), missingOrExtra("sourceRequirementIds", expectedSources, planSources));

        List<PlannedEntity> plannedEntities = requiredList(plan.entities(), "entities");
        Map<String, PlannedEntity> entityByName = new HashMap<>();
        for (PlannedEntity entity : plannedEntities) {
            require(entity != null && nonblank(entity.name()), "Every planned entity must have a name.");
            require(entityByName.putIfAbsent(canonical(entity.name()), entity) == null,
                    "Plan contains duplicate entity '" + entity.name() + "'.");
            require(draft.entities().stream().anyMatch(confirmed -> confirmed.name().equals(entity.name())),
                    "Plan must preserve the exact confirmed entity name '" + entity.name() + "'.");
            validateRefs(entity.sourceRequirementIds(), expectedSources, "entity '" + entity.name() + "'");
            require(entity.sourceRequirementIds().contains("entity:" + matchingName(draft, entity.name())),
                    "Planned entity '" + entity.name() + "' is missing its confirmed entity source reference.");
            validateFields(draft, entity, expectedSources);
        }
        require(entityByName.size() == draft.entities().size(), "Plan must include every confirmed entity and must not add entities.");
        for (RequirementDraft.Entity entity : draft.entities()) {
            require(entityByName.containsKey(canonical(entity.name())), "Plan is missing confirmed entity '" + entity.name() + "'.");
        }

        List<AcceptanceCriterion> criteria = requiredList(plan.acceptanceCriteria(), "acceptanceCriteria");
        Map<String, AcceptanceCriterion> criterionById = new HashMap<>();
        for (AcceptanceCriterion criterion : criteria) {
            require(criterion != null && nonblank(criterion.id()) && nonblank(criterion.description()),
                    "Every acceptance criterion needs an id and description.");
            require(criterionById.putIfAbsent(criterion.id(), criterion) == null,
                    "Plan contains duplicate acceptance criterion id '" + criterion.id() + "'.");
            validateRefs(criterion.sourceRequirementIds(), expectedSources, "acceptance criterion '" + criterion.id() + "'");
            require(!criterion.sourceRequirementIds().isEmpty(), "Acceptance criterion '" + criterion.id() + "' must trace to a confirmed requirement.");
        }

        List<ApiOperation> operations = requiredList(plan.apiOperations(), "apiOperations");
        Set<String> operationRefs = new HashSet<>();
        Map<String, Map<String, String>> crudPaths = new HashMap<>();
        for (ApiOperation operation : operations) {
            require(operation != null && nonblank(operation.operation()) && nonblank(operation.method())
                    && nonblank(operation.path()) && nonblank(operation.description()),
                    "Every API operation needs an operation, method, path, and description.");
            String method = operation.method().toUpperCase(Locale.ROOT);
            require(Set.of("GET", "POST", "PUT", "DELETE").contains(method),
                    "API operation '" + operation.operation() + "' uses unsupported HTTP method '" + operation.method() + "'.");
            validateApiPath(operation.path());
            require(nonblank(operation.entity()), "API operation '" + operation.operation() + "' must name its entity.");
            require(entityByName.containsKey(canonical(operation.entity())),
                    "API operation '" + operation.operation() + "' references unconfirmed entity '" + operation.entity() + "'.");
            require(draft.entities().stream().anyMatch(entity -> entity.name().equals(operation.entity())),
                    "API operation '" + operation.operation() + "' must preserve the exact confirmed entity name.");
            validateRefs(operation.sourceRequirementIds(), expectedSources, "API operation '" + operation.operation() + "'");
            require(!operation.sourceRequirementIds().isEmpty(), "API operation '" + operation.operation() + "' must trace to a confirmed requirement.");
            validateCriterionRefs(operation.acceptanceCriterionIds(), criterionById.keySet(), "API operation '" + operation.operation() + "'");
            operationRefs.addAll(operation.sourceRequirementIds());
            String kind = crudOperationKind(operation);
            require(kind != null, "API operation '" + operation.operation() + "' is outside the supported CRUD route shape.");
            Map<String, String> entityPaths = crudPaths.computeIfAbsent(canonical(operation.entity()), ignored -> new HashMap<>());
            require(entityPaths.putIfAbsent(kind, operation.path()) == null,
                    "Entity '" + operation.entity() + "' has more than one " + kind + " API operation.");
        }

        List<Page> pages = requiredList(plan.pages(), "pages");
        Set<String> pageRefs = new HashSet<>();
        for (Page page : pages) {
            require(page != null && nonblank(page.name()) && nonblank(page.description()), "Every planned page needs a name and description.");
            validateRefs(page.sourceRequirementIds(), expectedSources, "page '" + page.name() + "'");
            require(!page.sourceRequirementIds().isEmpty(), "Page '" + page.name() + "' must trace to a confirmed requirement.");
            validateCriterionRefs(page.acceptanceCriterionIds(), criterionById.keySet(), "page '" + page.name() + "'");
            pageRefs.addAll(page.sourceRequirementIds());
        }

        Set<String> criterionRefs = new HashSet<>();
        for (AcceptanceCriterion criterion : criteria) criterionRefs.addAll(criterion.sourceRequirementIds());
        Set<String> unsupportedRefs = new HashSet<>();
        List<UnsupportedRequirement> unsupported = requiredList(plan.unsupportedRequirements(), "unsupportedRequirements");
        for (UnsupportedRequirement item : unsupported) {
            require(item != null && nonblank(item.requirement()) && nonblank(item.reason()),
                    "Every unsupported requirement needs a requirement and reason.");
            validateRefs(item.sourceRequirementIds(), expectedSources, "unsupported requirement '" + item.requirement() + "'");
            require(!item.sourceRequirementIds().isEmpty(), "Unsupported requirements must reference the confirmed source.");
            unsupportedRefs.addAll(item.sourceRequirementIds());
        }
        for (String featureId : categoryIds(expectedSources, "feature:")) {
            require(criterionRefs.contains(featureId) || unsupportedRefs.contains(featureId),
                    "Confirmed feature '" + display(sourceRequirements, featureId) + "' has no acceptance criterion or unsupported report.");
            require(operationRefs.contains(featureId) || pageRefs.contains(featureId) || unsupportedRefs.contains(featureId),
                    "Confirmed feature '" + display(sourceRequirements, featureId) + "' is not mapped to an API operation or page, or reported unsupported.");
        }
        for (String screenId : categoryIds(expectedSources, "screen:")) {
            require(pageRefs.contains(screenId) || unsupportedRefs.contains(screenId), "Confirmed screen '" + display(sourceRequirements, screenId) + "' is missing from planned pages or unsupported requirements.");
            require(criterionRefs.contains(screenId) || unsupportedRefs.contains(screenId), "Confirmed screen '" + display(sourceRequirements, screenId) + "' has no acceptance criterion or unsupported report.");
        }
        for (String entityId : categoryIds(expectedSources, "entity:")) {
            require(criterionRefs.contains(entityId) || unsupportedRefs.contains(entityId), "Confirmed entity '" + display(sourceRequirements, entityId) + "' has no acceptance criterion or unsupported report.");
            require(operationRefs.contains(entityId) || unsupportedRefs.contains(entityId), "Confirmed entity '" + display(sourceRequirements, entityId) + "' is missing from planned API operations or unsupported requirements.");
            require(pageRefs.contains(entityId) || unsupportedRefs.contains(entityId), "Confirmed entity '" + display(sourceRequirements, entityId) + "' is missing from planned pages or unsupported requirements.");
        }
        Set<String> otherActionableRefs = new HashSet<>();
        otherActionableRefs.addAll(categoryIds(expectedSources, "user:"));
        otherActionableRefs.addAll(categoryIds(expectedSources, "constraint:"));
        if (expectedSources.contains("authentication")) otherActionableRefs.add("authentication");
        for (String requirementId : otherActionableRefs) {
            require(criterionRefs.contains(requirementId) || unsupportedRefs.contains(requirementId),
                    "Confirmed requirement '" + display(sourceRequirements, requirementId) + "' has no acceptance criterion or unsupported report.");
        }

        validateAssumptions(draft, plan.assumptions(), expectedSources);
        for (String knownUnsupported : knownUnsupportedIds(draft, sourceRequirements)) {
            require(unsupportedRefs.contains(knownUnsupported), "Unsupported confirmed requirement was not reported: "
                    + display(sourceRequirements, knownUnsupported) + ".");
        }

        List<String> blockers = requiredList(plan.blockers(), "blockers");
        for (String blocker : blockers) require(nonblank(blocker), "Plan blockers cannot be blank.");
        boolean blockingUnsupported = unsupported.stream().anyMatch(UnsupportedRequirement::blocking);
        require(!blockingUnsupported || !blockers.isEmpty(), "A blocking unsupported requirement must also appear in blockers.");
        List<PlanDependency> dependencies = requiredList(plan.dependencies(), "dependencies");
        for (PlanDependency dependency : dependencies) {
            require(dependency != null && nonblank(dependency.description()), "Every plan dependency needs a description.");
            validateRefs(dependency.sourceRequirementIds(), expectedSources, "plan dependency '" + dependency.description() + "'");
            require(!dependency.sourceRequirementIds().isEmpty(), "Every plan dependency must cite a confirmed requirement.");
        }
        validateCrudPaths(plannedEntities, crudPaths);
        return plan;
    }

    private void validateApiPath(String path) {
        require(path.startsWith("/api/") && !path.contains("\\") && !path.contains("?") && !path.contains("#")
                        && !path.contains("%"), "API operation paths must be safe /api/ paths without query or fragment data.");
        String[] segments = path.split("/", -1);
        require(segments.length >= 3 && segments[0].isEmpty() && "api".equals(segments[1]),
                "API operation paths must start with /api/ and contain a resource path.");
        int parameterCount = 0;
        for (int index = 2; index < segments.length; index++) {
            String segment = segments[index];
            boolean parameter = API_PARAMETER.matcher(segment).matches();
            require((parameter || API_SEGMENT.matcher(segment).matches()) && !".".equals(segment) && !"..".equals(segment),
                    "API operation path contains an invalid route segment.");
            require(!parameter || index == segments.length - 1,
                    "A CRUD path parameter must be the final route segment.");
            if (parameter) parameterCount++;
        }
        require(parameterCount <= 1, "A CRUD item path can contain only one path parameter.");
    }

    private String crudOperationKind(ApiOperation operation) {
        boolean itemPath = API_PARAMETER.matcher(operation.path().substring(operation.path().lastIndexOf('/') + 1)).matches();
        return switch (operation.method().toUpperCase(Locale.ROOT)) {
            case "GET" -> itemPath ? "get" : "list";
            case "POST" -> itemPath ? null : "create";
            case "PUT" -> itemPath ? "update" : null;
            case "DELETE" -> itemPath ? "delete" : null;
            default -> null;
        };
    }

    private void validateCrudPaths(List<PlannedEntity> entities, Map<String, Map<String, String>> pathsByEntity) {
        for (PlannedEntity entity : entities) {
            Map<String, String> paths = pathsByEntity.getOrDefault(canonical(entity.name()), Map.of());
            require(paths.keySet().equals(CRUD_OPERATIONS), "Entity '" + entity.name()
                    + "' must define collection GET/POST and item GET/PUT/DELETE operations for the CRUD template.");
            String collection = paths.get("list");
            String item = paths.get("get");
            require(collection.equals(paths.get("create")), "Entity '" + entity.name() + "' GET and POST must share one collection route.");
            require(item.equals(paths.get("update")) && item.equals(paths.get("delete")),
                    "Entity '" + entity.name() + "' GET, PUT, and DELETE must share one item route.");
            String itemParameter = item.substring(item.lastIndexOf('/') + 1);
            require(item.equals(collection + "/" + itemParameter), "Entity '" + entity.name()
                    + "' item route must be the collection route followed by its identifier parameter.");
        }
    }

    public boolean hasBlockingRequirements(ImplementationPlan plan) {
        return !plan.blockers().isEmpty() || plan.unsupportedRequirements().stream().anyMatch(UnsupportedRequirement::blocking);
    }

    public static String fieldId(String entityName, String fieldName) {
        return "field:" + entityName + "." + fieldName;
    }

    private void validateFields(RequirementDraft draft, PlannedEntity planned, Set<String> expectedSources) {
        RequirementDraft.Entity requested = draft.entities().stream()
                .filter(entity -> same(entity.name(), planned.name())).findFirst().orElseThrow();
        List<PlannedField> fields = requiredList(planned.fields(), "fields for entity '" + planned.name() + "'");
        Map<String, PlannedField> fieldsByName = new HashMap<>();
        for (PlannedField field : fields) {
            require(field != null && nonblank(field.name()) && nonblank(field.type()),
                    "Every planned field in '" + planned.name() + "' needs a name and type.");
            require(fieldsByName.putIfAbsent(canonical(field.name()), field) == null,
                    "Plan contains duplicate field '" + field.name() + "' in entity '" + planned.name() + "'.");
        }
        Set<String> requestedFieldNames = new HashSet<>();
        for (RequirementDraft.Field field : safe(requested.fields())) requestedFieldNames.add(canonical(field.name()));
        require(fieldsByName.keySet().equals(requestedFieldNames),
                "Plan fields for '" + planned.name() + "' must match the confirmed fields exactly.");
        for (PlannedField field : fields) {
            validateRefs(field.sourceRequirementIds(), expectedSources, "field '" + planned.name() + "." + field.name() + "'");
            require(field.sourceRequirementIds().contains(fieldId(requested.name(), matchingField(requested, field.name()))),
                    "Planned field '" + planned.name() + "." + field.name() + "' is missing its confirmed source reference.");
        }
        for (RequirementDraft.Field field : safe(requested.fields())) {
            PlannedField plannedField = fieldsByName.get(canonical(field.name()));
            require(plannedField != null, "Plan is missing confirmed field '" + planned.name() + "." + field.name() + "'.");
            require(plannedField.name().equals(field.name()), "Plan changed the confirmed name of field '" + planned.name() + "." + field.name() + "'.");
            require(plannedField.type().equals(field.type()), "Plan changed the confirmed type of '" + planned.name() + "." + field.name() + "'.");
        }
    }

    private void validateAssumptions(RequirementDraft draft, List<PlanAssumption> assumptions, Set<String> expectedSources) {
        List<PlanAssumption> planAssumptions = requiredList(assumptions, "assumptions");
        Map<String, PlanAssumption> found = new HashMap<>();
        for (PlanAssumption assumption : planAssumptions) {
            require(assumption != null && nonblank(assumption.statement()), "Every plan assumption needs a statement.");
            validateRefs(assumption.sourceRequirementIds(), expectedSources, "plan assumption '" + assumption.statement() + "'");
            require(assumption.sourceRequirementIds().contains("assumption:" + assumption.statement()),
                    "Plan assumptions must cite the exact confirmed assumption text.");
            require(found.putIfAbsent(canonical(assumption.statement()), assumption) == null,
                    "Plan contains duplicate assumptions.");
        }
        Set<String> confirmed = new HashSet<>();
        for (String assumption : draft.assumptions()) confirmed.add(canonical(assumption));
        require(found.keySet().equals(confirmed), "Plan assumptions must exactly match assumptions explicitly confirmed by the user; do not add or omit assumptions.");
    }

    private void validateRefs(List<String> refs, Set<String> expected, String owner) {
        require(refs != null, owner + " is missing sourceRequirementIds.");
        for (String ref : refs) require(expected.contains(ref), owner + " contains unknown source requirement id '" + ref + "'.");
    }

    private void validateCriterionRefs(List<String> refs, Set<String> criteria, String owner) {
        require(refs != null, owner + " is missing acceptanceCriterionIds.");
        for (String ref : refs) require(criteria.contains(ref), owner + " references unknown acceptance criterion id '" + ref + "'.");
    }

    private Set<String> distinctSet(List<String> values, String name) {
        require(values != null, "Plan is missing " + name + ".");
        Set<String> result = new LinkedHashSet<>();
        for (String value : values) {
            require(nonblank(value), name + " cannot contain blank values.");
            require(result.add(value), name + " contains duplicate source id '" + value + "'.");
        }
        return result;
    }

    private Set<String> categoryIds(Set<String> ids, String prefix) {
        Set<String> result = new HashSet<>();
        for (String id : ids) if (id.startsWith(prefix)) result.add(id);
        return result;
    }

    private Set<String> knownUnsupportedIds(RequirementDraft draft, List<SourceRequirement> sources) {
        Set<String> result = new HashSet<>();
        if (hasAuthenticationRequirement(draft.authentication())) result.add("authentication");
        for (SourceRequirement source : sources) {
            if (source.id().startsWith("feature:") || source.id().startsWith("screen:")
                    || source.id().startsWith("constraint:") || source.id().equals("app:purpose")) {
                if (UNSUPPORTED_PATTERN.matcher(source.description()).find()) result.add(source.id());
            }
        }
        return result;
    }

    private String missingOrExtra(String name, Set<String> expected, Set<String> actual) {
        Set<String> missing = new HashSet<>(expected); missing.removeAll(actual);
        Set<String> extra = new HashSet<>(actual); extra.removeAll(expected);
        return name + " must map exactly to confirmed requirements; missing=" + missing + ", extra=" + extra + ".";
    }

    private String display(List<SourceRequirement> sources, String id) {
        return sources.stream().filter(source -> source.id().equals(id)).map(SourceRequirement::description).findFirst().orElse(id);
    }

    private String matchingName(RequirementDraft draft, String value) {
        return draft.entities().stream().map(RequirementDraft.Entity::name).filter(name -> same(name, value)).findFirst().orElse(value);
    }

    private String matchingField(RequirementDraft.Entity entity, String value) {
        return safe(entity.fields()).stream().map(RequirementDraft.Field::name).filter(name -> same(name, value)).findFirst().orElse(value);
    }

    private void add(Map<String, String> sources, String id, String description) {
        if (nonblank(description)) require(sources.putIfAbsent(id, description) == null,
                "Confirmed requirements contain duplicate source item '" + description + "'.");
    }

    private <T> List<T> requiredList(List<T> values, String name) {
        require(values != null, "Plan is missing " + name + ".");
        return values;
    }

    private List<RequirementDraft.Field> safe(List<RequirementDraft.Field> fields) {
        return fields == null ? List.of() : fields;
    }

    private String canonical(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean same(String left, String right) {
        return canonical(left).equals(canonical(right));
    }

    private boolean nonblank(String value) {
        return value != null && !value.isBlank();
    }

    private boolean hasAuthenticationRequirement(String value) {
        return nonblank(value) && !Set.of("none", "no authentication", "not required", "n/a")
                .contains(canonical(value));
    }

    private void require(boolean condition, String reason) {
        if (!condition) throw new PlanningException(reason, false);
    }
}
