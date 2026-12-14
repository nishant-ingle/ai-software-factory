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
import dev.softwarefactory.backend.BackendNames;
import dev.softwarefactory.requirements.RequirementDraft;
import java.util.ArrayList;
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
    private static final Pattern NEGATED_CAPABILITY_SUFFIX = Pattern.compile(
            "(?i)\\b(?:no|without|not|never|avoid|exclude|do not|does not)(?:(?!\\bbut\\b)[\\s,]+[\\w-]+){0,12}[\\s,]*$");
    private static final Pattern NEGATED_AUTHENTICATION = Pattern.compile(
            "(?i)(?:\\b(?:no|without|not|never|avoid|exclude|do not|does not)(?:\\s+\\w+){0,3}\\s+(?:authentication|login|sign[ -]?in)\\b"
                    + "|\\b(?:authentication|login|sign[ -]?in)\\b(?:\\s+\\w+){0,2}\\s+(?:not required|not needed|is unnecessary|is not required|isn't required)\\b)");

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
                try {
                    BackendNames.normalizeType(field.type());
                } catch (IllegalArgumentException unsupportedType) {
                    throw new PlanningException("Confirmed field '" + entity.name() + "." + field.name()
                            + "' has unsupported type '" + field.type()
                            + "'. Use string, integer, long, number, boolean, date, datetime, or uuid.", false, unsupportedType);
                }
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
        require(!plannedEntities.isEmpty(), "A supported CRUD application must include every confirmed entity and at least one confirmed entity.");
        Map<String, PlannedEntity> entityByName = new HashMap<>();
        for (PlannedEntity entity : plannedEntities) {
            require(entity != null && nonblank(entity.name()), "Every planned entity must have a name.");
            require(entityByName.putIfAbsent(canonical(entity.name()), entity) == null,
                    "Plan contains duplicate entity '" + entity.name() + "'.");
            RequirementDraft.Entity confirmedEntity = draft.entities().stream()
                    .filter(confirmed -> canonical(confirmed.name()).equals(canonical(entity.name())))
                    .findFirst().orElse(null);
            require(confirmedEntity != null, "Plan contains unconfirmed entity '" + entity.name() + "'.");
            require(confirmedEntity.name().equals(entity.name()), "Planned entity name '" + entity.name()
                    + "' must exactly match confirmed name '" + confirmedEntity.name() + "'.");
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

    /**
     * Adds a precise, source-derived acceptance criterion when the planner mapped a confirmed
     * screen to a page but omitted the criterion link. It does not repair missing pages or
     * override an explicit unsupported-requirement report.
     */
    public ImplementationPlan completeSafeTraceabilityGaps(RequirementDraft draft, ImplementationPlan plan) {
        List<SourceRequirement> catalog = sourceRequirements(draft);
        List<String> rootSources = mergeRefs(plan.sourceRequirementIds(),
                catalog.stream().map(SourceRequirement::id).toList());
        List<UnsupportedRequirement> unsupportedRequirements = repairUnsupportedSourceRefs(
                plan.unsupportedRequirements(), catalog);

        List<PlannedEntity> entities = new ArrayList<>();
        for (PlannedEntity entity : plan.entities()) {
            RequirementDraft.Entity confirmed = draft.entities().stream()
                    .filter(item -> item.name().equals(entity.name())).findFirst().orElse(null);
            if (confirmed == null) {
                entities.add(entity);
                continue;
            }
            List<PlannedField> fields = new ArrayList<>();
            for (PlannedField field : safe(entity.fields())) {
                boolean confirmedField = safe(confirmed.fields()).stream().anyMatch(item -> item.name().equals(field.name()));
                List<String> refs = confirmedField
                        ? mergeRefs(field.sourceRequirementIds(), List.of(fieldId(confirmed.name(), field.name())))
                        : field.sourceRequirementIds();
                fields.add(new PlannedField(field.name(), field.type(), field.optional(), refs));
            }
            entities.add(new PlannedEntity(entity.name(), entity.description(), fields,
                    mergeRefs(entity.sourceRequirementIds(), List.of("entity:" + confirmed.name()))));
        }

        List<ApiOperation> operations = new ArrayList<>();
        for (ApiOperation operation : plan.apiOperations()) {
            boolean confirmedEntity = draft.entities().stream().anyMatch(entity -> entity.name().equals(operation.entity()));
            List<String> refs = confirmedEntity
                    ? mergeRefs(operation.sourceRequirementIds(), List.of("entity:" + operation.entity()))
                    : operation.sourceRequirementIds();
            operations.add(new ApiOperation(operation.entity(), operation.operation(), operation.method(), normalizeCrudPath(operation.path()),
                    operation.description(), refs, operation.acceptanceCriterionIds()));
        }

        List<AcceptanceCriterion> criteria = new ArrayList<>(plan.acceptanceCriteria());
        List<Page> pages = new ArrayList<>(plan.pages());
        mapEquivalentConfirmedScreens(catalog, pages, unsupportedRequirements);
        boolean singleCrudEntity = draft.entities().size() == 1 && entities.size() == 1
                && operations.stream().filter(operation -> same(operation.entity(), draft.entities().getFirst().name()))
                        .map(this::crudOperationKind).collect(java.util.stream.Collectors.toSet()).equals(CRUD_OPERATIONS);
        for (RequirementDraft.Entity confirmed : draft.entities()) {
            String entitySource = "entity:" + confirmed.name();
            Set<String> entityFeatures = new LinkedHashSet<>();
            for (ApiOperation operation : operations) {
                if (!same(operation.entity(), confirmed.name())) continue;
                for (String sourceId : safe(operation.sourceRequirementIds()))
                    if (sourceId.startsWith("feature:")) entityFeatures.add(sourceId);
            }
            for (int index = 0; index < pages.size(); index++) {
                Page page = pages.get(index);
                boolean sharesEntityFeature = safe(page.sourceRequirementIds()).stream().anyMatch(entityFeatures::contains);
                boolean namesEntity = canonical(page.name() + " " + page.description()).contains(canonical(confirmed.name()));
                boolean unambiguousCrudPage = singleCrudEntity
                        && (isEntityCrudPage(page.name() + " " + page.description())
                                || (draft.screens().isEmpty() && pages.size() == 1));
                if (!sharesEntityFeature && !namesEntity && !unambiguousCrudPage) continue;
                pages.set(index, new Page(page.name(), page.description(), mergeRefs(page.sourceRequirementIds(), List.of(entitySource)),
                        page.acceptanceCriterionIds()));
            }
        }
        mapUnlinkedCollectionRefinements(draft, catalog, operations, pages);
        // The planner's explicit acceptanceCriterionIds links are authoritative. Close the
        // source references over those links so an omitted edge is repaired only when another
        // plan element already establishes the relationship.
        for (int pass = 0; pass < 2; pass++) {
            Map<String, Set<String>> sourcesByCriterion = new HashMap<>();
            for (AcceptanceCriterion criterion : criteria)
                sourcesByCriterion.computeIfAbsent(criterion.id(), ignored -> new LinkedHashSet<>())
                        .addAll(safe(criterion.sourceRequirementIds()));
            for (ApiOperation operation : operations) for (String id : safe(operation.acceptanceCriterionIds()))
                sourcesByCriterion.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).addAll(safe(operation.sourceRequirementIds()));
            for (Page page : pages) for (String id : safe(page.acceptanceCriterionIds()))
                sourcesByCriterion.computeIfAbsent(id, ignored -> new LinkedHashSet<>()).addAll(safe(page.sourceRequirementIds()));

            List<AcceptanceCriterion> linkedCriteria = new ArrayList<>();
            for (AcceptanceCriterion criterion : criteria)
                linkedCriteria.add(new AcceptanceCriterion(criterion.id(), criterion.description(),
                        mergeRefs(criterion.sourceRequirementIds(), sourcesByCriterion.getOrDefault(criterion.id(), Set.of()))));
            criteria = linkedCriteria;

            Map<String, Set<String>> sourcesByCriterionId = new HashMap<>();
            for (AcceptanceCriterion criterion : criteria)
                sourcesByCriterionId.put(criterion.id(), new LinkedHashSet<>(safe(criterion.sourceRequirementIds())));
            List<ApiOperation> linkedOperations = new ArrayList<>();
            for (ApiOperation operation : operations) {
                Set<String> linkedSources = new LinkedHashSet<>();
                for (String id : safe(operation.acceptanceCriterionIds()))
                    linkedSources.addAll(sourcesByCriterionId.getOrDefault(id, Set.of()));
                linkedOperations.add(new ApiOperation(operation.entity(), operation.operation(), operation.method(), operation.path(),
                        operation.description(), mergeRefs(operation.sourceRequirementIds(), linkedSources), operation.acceptanceCriterionIds()));
            }
            operations = linkedOperations;
            List<Page> linkedPages = new ArrayList<>();
            for (Page page : pages) {
                Set<String> linkedSources = new LinkedHashSet<>();
                for (String id : safe(page.acceptanceCriterionIds()))
                    linkedSources.addAll(sourcesByCriterionId.getOrDefault(id, Set.of()));
                linkedPages.add(new Page(page.name(), page.description(), mergeRefs(page.sourceRequirementIds(), linkedSources),
                        page.acceptanceCriterionIds()));
            }
            pages = linkedPages;
        }

        Set<String> criterionIds = new HashSet<>();
        Set<String> criterionSources = new HashSet<>();
        for (AcceptanceCriterion criterion : criteria) {
            criterionIds.add(criterion.id());
            criterionSources.addAll(safe(criterion.sourceRequirementIds()));
        }
        Set<String> unsupportedSources = new HashSet<>();
        for (UnsupportedRequirement item : safe(unsupportedRequirements))
            unsupportedSources.addAll(safe(item.sourceRequirementIds()));

        int nextId = 1;
        for (String screen : safe(draft.screens())) {
            String sourceId = "screen:" + screen;
            boolean alreadyCovered = criterionSources.contains(sourceId) || unsupportedSources.contains(sourceId);
            boolean mappedToPage = pages.stream().anyMatch(page -> safe(page.sourceRequirementIds()).contains(sourceId));
            if (alreadyCovered || !mappedToPage) continue;

            String criterionId;
            do {
                criterionId = "AC-SCREEN-" + nextId++;
            } while (criterionIds.contains(criterionId));
            criterionIds.add(criterionId);
            criteria.add(new AcceptanceCriterion(criterionId,
                    "The planned screen satisfies the confirmed requirement: " + screen, List.of(sourceId)));
            criterionSources.add(sourceId);

            for (int index = 0; index < pages.size(); index++) {
                Page page = pages.get(index);
                if (!safe(page.sourceRequirementIds()).contains(sourceId)) continue;
                List<String> pageCriterionIds = new ArrayList<>(safe(page.acceptanceCriterionIds()));
                if (!pageCriterionIds.contains(criterionId)) pageCriterionIds.add(criterionId);
                pages.set(index, new Page(page.name(), page.description(), page.sourceRequirementIds(), pageCriterionIds));
            }
        }

        Set<String> unsupportedConfirmed = knownUnsupportedIds(draft, catalog);
        for (String prefix : List.of("feature:", "entity:", "user:", "constraint:")) {
            for (SourceRequirement source : catalog) {
                if (!source.id().startsWith(prefix)) continue;
                boolean alreadyCovered = criteria.stream().anyMatch(criterion ->
                        safe(criterion.sourceRequirementIds()).contains(source.id()))
                        || unsupportedSources.contains(source.id());
                if (alreadyCovered) continue;
                if (unsupportedConfirmed.contains(source.id())) continue;
                boolean mappedToPlanElement = operations.stream().anyMatch(operation ->
                        safe(operation.sourceRequirementIds()).contains(source.id()))
                        || pages.stream().anyMatch(page -> safe(page.sourceRequirementIds()).contains(source.id()));
                if (!mappedToPlanElement && (prefix.equals("feature:") || prefix.equals("entity:"))) continue;

                String criterionId;
                do {
                    criterionId = "AC-TRACE-" + nextId++;
                } while (criterionIds.contains(criterionId));
                criterionIds.add(criterionId);
                criteria.add(new AcceptanceCriterion(criterionId,
                        "The generated app satisfies the confirmed requirement: " + source.description(),
                        List.of(source.id())));
                for (int index = 0; index < operations.size(); index++) {
                    ApiOperation operation = operations.get(index);
                    if (!safe(operation.sourceRequirementIds()).contains(source.id())) continue;
                    List<String> linkedCriteria = new ArrayList<>(safe(operation.acceptanceCriterionIds()));
                    linkedCriteria.add(criterionId);
                    operations.set(index, new ApiOperation(operation.entity(), operation.operation(), operation.method(),
                            operation.path(), operation.description(), operation.sourceRequirementIds(), linkedCriteria));
                }
                for (int index = 0; index < pages.size(); index++) {
                    Page page = pages.get(index);
                    if (!safe(page.sourceRequirementIds()).contains(source.id())) continue;
                    List<String> linkedCriteria = new ArrayList<>(safe(page.acceptanceCriterionIds()));
                    linkedCriteria.add(criterionId);
                    pages.set(index, new Page(page.name(), page.description(), page.sourceRequirementIds(), linkedCriteria));
                }
            }
        }

        List<PlanDependency> dependencies = plan.dependencies();
        if (dependencies != null) {
            dependencies = dependencies.stream().filter(dependency -> dependency == null
                    || !nonblank(dependency.description()) || !safe(dependency.sourceRequirementIds()).isEmpty()).toList();
        }
        return new ImplementationPlan(plan.schemaVersion(), plan.appName(), plan.purpose(), rootSources,
                entities, operations, pages, criteria, plan.assumptions(), unsupportedRequirements,
                plan.blockers(), dependencies);
    }

    /** Maps differently worded confirmed screen labels onto an existing page only when their
     * normalized labels identify the same action and subject uniquely. */
    private void mapEquivalentConfirmedScreens(List<SourceRequirement> catalog, List<Page> pages,
            List<UnsupportedRequirement> unsupportedRequirements) {
        Set<String> unsupportedSources = new HashSet<>();
        for (UnsupportedRequirement item : safe(unsupportedRequirements))
            unsupportedSources.addAll(safe(item.sourceRequirementIds()));
        for (SourceRequirement source : catalog) {
            if (!source.id().startsWith("screen:") || unsupportedSources.contains(source.id())
                    || pages.stream().anyMatch(page -> safe(page.sourceRequirementIds()).contains(source.id()))) continue;
            Set<String> screenLabel = normalizedPageLabel(source.description());
            if (screenLabel.isEmpty()) continue;
            List<Integer> candidates = new ArrayList<>();
            for (int index = 0; index < pages.size(); index++)
                if (screenLabel.equals(normalizedPageLabel(pages.get(index).name()))) candidates.add(index);
            if (candidates.size() != 1) continue;
            int index = candidates.getFirst();
            Page page = pages.get(index);
            pages.set(index, new Page(page.name(), page.description(), mergeRefs(page.sourceRequirementIds(), List.of(source.id())),
                    page.acceptanceCriterionIds()));
        }
    }

    private Set<String> normalizedPageLabel(String label) {
        Set<String> ignored = Set.of("screen", "page", "form", "ui", "interface", "the", "a", "an", "of");
        Map<String, String> aliases = Map.ofEntries(
                Map.entry("create", "add"), Map.entry("new", "add"), Map.entry("insert", "add"),
                Map.entry("details", "view"), Map.entry("detail", "view"), Map.entry("show", "view"),
                Map.entry("modify", "edit"), Map.entry("update", "edit"),
                Map.entry("remove", "delete"), Map.entry("browse", "list"), Map.entry("overview", "list"));
        return Pattern.compile("[a-z0-9]+")
                .matcher(label == null ? "" : label.toLowerCase(Locale.ROOT))
                .results().map(java.util.regex.MatchResult::group)
                .filter(word -> !ignored.contains(word))
                .map(word -> aliases.getOrDefault(word, singularize(word)))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private String singularize(String word) {
        if (word.endsWith("ies") && word.length() > 3) return word.substring(0, word.length() - 3) + "y";
        if (word.endsWith("s") && !word.endsWith("ss") && word.length() > 1) return word.substring(0, word.length() - 1);
        return word;
    }

    /**
     * Maps a confirmed list refinement to an already planned collection API and list page when
     * both targets are unambiguous. This repairs omitted source links without creating plan
     * elements or guessing between entities/pages.
     */
    private void mapUnlinkedCollectionRefinements(RequirementDraft draft, List<SourceRequirement> catalog,
            List<ApiOperation> operations, List<Page> pages) {
        for (SourceRequirement source : catalog) {
            if (!source.id().startsWith("feature:") || !isCollectionRefinement(source.description())) continue;
            boolean alreadyMapped = operations.stream().anyMatch(operation -> safe(operation.sourceRequirementIds()).contains(source.id()))
                    || pages.stream().anyMatch(page -> safe(page.sourceRequirementIds()).contains(source.id()));
            if (alreadyMapped) continue;

            RequirementDraft.Entity entity = inferFeatureEntity(source.description(), safe(draft.entities()));
            if (entity == null) continue;
            List<ApiOperation> collectionReads = operations.stream()
                    .filter(operation -> same(operation.entity(), entity.name()))
                    .filter(operation -> "GET".equalsIgnoreCase(operation.method()))
                    .filter(operation -> nonblank(operation.path()) && !operation.path().contains("{"))
                    .toList();
            if (collectionReads.size() != 1) continue;

            Set<String> collectionReadFeatures = new HashSet<>();
            for (String id : safe(collectionReads.getFirst().sourceRequirementIds()))
                if (id.startsWith("feature:")) collectionReadFeatures.add(id);
            List<Integer> candidatePages = new ArrayList<>();
            for (int index = 0; index < pages.size(); index++) {
                Page page = pages.get(index);
                boolean refersToEntity = safe(page.sourceRequirementIds()).contains("entity:" + entity.name())
                        || mentionsEntity(page.name() + " " + page.description(), entity);
                boolean representsCollection = isCollectionPage(page.name() + " " + page.description())
                        || safe(page.sourceRequirementIds()).stream().anyMatch(collectionReadFeatures::contains);
                if (refersToEntity && representsCollection) candidatePages.add(index);
            }
            if (candidatePages.size() != 1) continue;

            ApiOperation collectionRead = collectionReads.getFirst();
            operations.set(operations.indexOf(collectionRead), new ApiOperation(collectionRead.entity(),
                    collectionRead.operation(), collectionRead.method(), collectionRead.path(), collectionRead.description(),
                    mergeRefs(collectionRead.sourceRequirementIds(), List.of(source.id())), collectionRead.acceptanceCriterionIds()));
            int pageIndex = candidatePages.getFirst();
            Page page = pages.get(pageIndex);
            pages.set(pageIndex, new Page(page.name(), page.description(),
                    mergeRefs(page.sourceRequirementIds(), List.of(source.id())), page.acceptanceCriterionIds()));
        }
    }

    private boolean isCollectionRefinement(String description) {
        return Pattern.compile("\\b(sort|sorting|order|ordering|filter|filtering|search|searching)\\b")
                .matcher(canonical(description)).find();
    }

    private boolean isCollectionPage(String description) {
        Set<String> collectionWords = Set.of("list", "overview", "inventory", "catalog", "directory",
                "browse", "table", "grid", "management", "dashboard", "tracker", "register");
        return words(description).stream().anyMatch(collectionWords::contains);
    }

    private boolean isEntityCrudPage(String description) {
        Set<String> crudPageWords = Set.of("add", "create", "new", "view", "detail", "show", "edit", "update",
                "delete", "remove", "list", "table", "grid", "catalog", "browse", "manage", "management",
                "tracker", "register", "inventory");
        return words(description).stream().anyMatch(crudPageWords::contains);
    }

    private RequirementDraft.Entity inferFeatureEntity(String description, List<RequirementDraft.Entity> entities) {
        List<RequirementDraft.Entity> named = entities.stream()
                .filter(entity -> mentionsEntity(description, entity)).toList();
        if (named.size() == 1) return named.getFirst();
        if (named.size() > 1) return null;

        List<RequirementDraft.Entity> fieldMatches = entities.stream().filter(entity -> safe(entity.fields()).stream()
                .anyMatch(field -> containsIdentifier(description, field.name()))).toList();
        if (fieldMatches.size() == 1) return fieldMatches.getFirst();
        return entities.size() == 1 ? entities.getFirst() : null;
    }

    private boolean mentionsEntity(String text, RequirementDraft.Entity entity) {
        List<String> entityWords = words(entity.name());
        if (entityWords.isEmpty()) return false;
        List<String> textWords = words(text);
        if (containsPhrase(textWords, entityWords)) return true;
        List<String> plural = new ArrayList<>(entityWords);
        int last = plural.size() - 1;
        plural.set(last, pluralize(plural.get(last)));
        return !plural.equals(entityWords) && containsPhrase(textWords, plural);
    }

    private boolean containsPhrase(List<String> text, List<String> phrase) {
        if (phrase.size() > text.size()) return false;
        for (int start = 0; start <= text.size() - phrase.size(); start++) {
            if (text.subList(start, start + phrase.size()).equals(phrase)) return true;
        }
        return false;
    }

    private List<String> words(String value) {
        return Pattern.compile("[a-z0-9]+")
                .matcher(value == null ? "" : value.toLowerCase(Locale.ROOT))
                .results().map(java.util.regex.MatchResult::group).toList();
    }

    private String pluralize(String word) {
        if (word.endsWith("y") && word.length() > 1 && !"aeiou".contains(word.substring(word.length() - 2, word.length() - 1)))
            return word.substring(0, word.length() - 1) + "ies";
        if (word.endsWith("s") || word.endsWith("x") || word.endsWith("ch") || word.endsWith("sh")) return word + "es";
        return word + "s";
    }

    private boolean containsIdentifier(String text, String identifier) {
        String normalizedText = canonical(text).replaceAll("[^a-z0-9]", "");
        String normalizedIdentifier = canonical(identifier).replaceAll("[^a-z0-9]", "");
        return !normalizedIdentifier.isEmpty() && normalizedText.contains(normalizedIdentifier);
    }

    private List<UnsupportedRequirement> repairUnsupportedSourceRefs(
            List<UnsupportedRequirement> requirements, List<SourceRequirement> catalog) {
        if (requirements == null) return null;
        List<UnsupportedRequirement> repaired = new ArrayList<>();
        for (UnsupportedRequirement requirement : requirements) {
            if (requirement == null || !safe(requirement.sourceRequirementIds()).isEmpty()) {
                repaired.add(requirement);
                continue;
            }
            Set<String> requirementCapabilities = unsupportedCapabilities(requirement.requirement());
            Set<String> refs = new LinkedHashSet<>();
            for (SourceRequirement source : catalog) {
                if (!containsUnsupportedNeed(source.description())) continue;
                Set<String> sourceCapabilities = unsupportedCapabilities(source.description());
                boolean authenticationMatch = source.id().equals("authentication")
                        && canonical(requirement.requirement()).matches(".*\\b(auth|authentication|login|sign.?in)\\b.*");
                if (authenticationMatch || sourceCapabilities.stream().anyMatch(requirementCapabilities::contains))
                    refs.add(source.id());
            }
            if (!refs.isEmpty()) {
                repaired.add(new UnsupportedRequirement(requirement.requirement(), requirement.reason(),
                        requirement.blocking(), List.copyOf(refs)));
            }
            // A source-less unsupported item that matches no confirmed unsupported need is a
            // planner invention (often a negated constraint); omit it and let validation check
            // that every positively requested unsupported capability is still reported.
        }
        return repaired;
    }

    private Set<String> unsupportedCapabilities(String description) {
        Set<String> capabilities = new HashSet<>();
        if (description == null) return capabilities;
        java.util.regex.Matcher matcher = UNSUPPORTED_PATTERN.matcher(description);
        while (matcher.find()) capabilities.add(canonical(matcher.group()));
        return capabilities;
    }

    private List<String> mergeRefs(List<String> existing, java.util.Collection<String> additions) {
        LinkedHashSet<String> merged = new LinkedHashSet<>(safe(existing));
        merged.addAll(additions);
        return List.copyOf(merged);
    }

    private String normalizeCrudPath(String path) {
        if (path == null) return null;
        int query = path.indexOf('?');
        int fragment = path.indexOf('#');
        int suffix = query < 0 ? fragment : fragment < 0 ? query : Math.min(query, fragment);
        return suffix < 0 ? path : path.substring(0, suffix);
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
            require(plannedField.optional() == field.optional(), "Plan changed the optionality of '" + planned.name() + "." + field.name() + "'.");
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
                if (containsUnsupportedNeed(source.description())) result.add(source.id());
            }
        }
        return result;
    }

    private boolean containsUnsupportedNeed(String description) {
        java.util.regex.Matcher matcher = UNSUPPORTED_PATTERN.matcher(description);
        while (matcher.find()) {
            String preceding = description.substring(0, matcher.start());
            String recent = preceding.substring(Math.max(0, preceding.length() - 96));
            if (!NEGATED_CAPABILITY_SUFFIX.matcher(recent).find()) return true;
        }
        return false;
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

    private <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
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
                .contains(canonical(value)) && !NEGATED_AUTHENTICATION.matcher(value).find();
    }

    private void require(boolean condition, String reason) {
        if (!condition) throw new PlanningException(reason, false);
    }
}
