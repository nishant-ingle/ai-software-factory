package dev.softwarefactory.preflight;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.SourceRequirement;
import dev.softwarefactory.planning.ImplementationPlan.UnsupportedRequirement;
import dev.softwarefactory.planning.PlannerAgent;
import dev.softwarefactory.planning.PlanningException;
import dev.softwarefactory.planning.PlanValidator;
import dev.softwarefactory.preflight.PreflightReport.Decision;
import dev.softwarefactory.preflight.PreflightReport.EnvironmentCheck;
import dev.softwarefactory.preflight.PreflightReport.Finding;
import dev.softwarefactory.preflight.PreflightReport.FindingStatus;
import dev.softwarefactory.runs.GenerationStageHandler;
import dev.softwarefactory.runs.RunContracts.Stage;
import dev.softwarefactory.runs.RunContracts.StageDisposition;
import dev.softwarefactory.runs.RunContracts.StageResult;
import io.temporal.failure.ApplicationFailure;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Assesses a confirmed request and persists the decision before any project workspace is created. */
@Component
public class PreflightStageHandler implements GenerationStageHandler {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final PlannerAgent planner;
    private final PlanValidator validator;
    private final PreflightCapabilityCatalog catalog;
    private final PreflightEnvironmentChecker environment;
    private final PreflightStore store;

    public PreflightStageHandler(JdbcTemplate db, ObjectMapper json, PlannerAgent planner, PlanValidator validator,
            PreflightCapabilityCatalog catalog, PreflightEnvironmentChecker environment, PreflightStore store) {
        this.db = db;
        this.json = json;
        this.planner = planner;
        this.validator = validator;
        this.catalog = catalog;
        this.environment = environment;
        this.store = store;
    }

    @Override public Stage stage() { return Stage.PREFLIGHT; }

    @Override
    public StageResult execute(UUID runId, Path workspacePath, int attempt, StageResult repairContext) {
        Snapshot snapshot = loadSnapshot(runId);
        List<String> blockers = new ArrayList<>();
        List<SourceRequirement> sources;
        try {
            sources = validator.sourceRequirements(snapshot.requirements());
        } catch (PlanningException invalidSource) {
            sources = fallbackSources(snapshot.requirements());
            blockers.add("The confirmed requirements cannot be represented by the current application model: "
                    + redact(invalidSource.getMessage()));
        }

        List<EnvironmentCheck> environmentChecks = environment.check();
        for (EnvironmentCheck check : environmentChecks) {
            if (!"PASS".equals(check.status())) blockers.add(check.name() + ": " + check.summary());
        }

        LinkedHashMap<String, String> unsupportedReasons = new LinkedHashMap<>();
        LinkedHashMap<String, List<String>> unsupportedEvidence = new LinkedHashMap<>();
        for (SourceRequirement source : sources) {
            List<PreflightCapabilityCatalog.UnsupportedMatch> matches = catalog.unsupportedIn(source);
            if (matches.isEmpty()) continue;
            String reason = matches.stream().map(match -> match.label() + ": " + match.explanation())
                    .distinct().reduce((left, right) -> left + " " + right).orElseThrow();
            unsupportedReasons.put(source.id(), reason);
            unsupportedEvidence.put(source.id(), matches.stream().map(match -> "catalog-rule:" + match.id()).toList());
            blockers.add(redact(source.description()) + ": " + reason);
        }

        ImplementationPlan candidatePlan = null;
        boolean plannerCouldNotAssess = false;
        if (blockers.isEmpty()) {
            try {
                candidatePlan = validator.validate(snapshot.requirements(), planner.createPlan(snapshot.requirements()));
            } catch (PlanningException error) {
                if (error.retryable()) throw ApplicationFailure.newFailure(error.getMessage(), "PreflightProviderFailure");
                plannerCouldNotAssess = true;
                blockers.add("The factory could not verify a complete implementation plan: " + redact(error.getMessage()));
            }
        }

        if (candidatePlan != null) {
            for (UnsupportedRequirement unsupported : safe(candidatePlan.unsupportedRequirements())) {
                String reason = redact(unsupported.reason());
                blockers.add(redact(unsupported.requirement()) + ": " + reason);
                for (String id : safe(unsupported.sourceRequirementIds())) {
                    unsupportedReasons.merge(id, reason,
                            (previous, next) -> previous.contains(next) ? previous : previous + " " + next);
                    unsupportedEvidence.merge(id, List.of("plan.unsupportedRequirements:" + unsupported.requirement()),
                            (previous, next) -> merge(previous, next));
                }
            }
            for (String blocker : safe(candidatePlan.blockers())) blockers.add(redact(blocker));
        }

        boolean environmentReady = environmentChecks.stream().allMatch(check -> "PASS".equals(check.status()));
        boolean assessmentIncomplete = plannerCouldNotAssess || candidatePlan == null || !environmentReady;
        LinkedHashMap<String, List<String>> evidenceBySource = new LinkedHashMap<>();
        LinkedHashSet<String> unmappedSources = new LinkedHashSet<>();
        for (SourceRequirement source : sources)
            evidenceBySource.put(source.id(), unsupportedEvidence.getOrDefault(source.id(), List.of()));
        if (candidatePlan != null) {
            for (SourceRequirement source : sources) {
                List<String> evidence = requirementEvidence(snapshot.requirements(), candidatePlan, source);
                if (unsupportedEvidence.containsKey(source.id())) evidence = merge(evidence, unsupportedEvidence.get(source.id()));
                evidenceBySource.put(source.id(), evidence);
                if (evidence.isEmpty() && unsupportedReasons.get(source.id()) == null) {
                    unmappedSources.add(source.id());
                    blockers.add("The factory could not connect this requirement to an acceptance criterion or generated plan element: "
                            + redact(source.description()));
                }
            }
        }
        boolean ready = blockers.isEmpty() && candidatePlan != null;
        List<Finding> findings = new ArrayList<>();
        for (SourceRequirement source : sources) {
            String unsupported = unsupportedReasons.get(source.id());
            FindingStatus status = unsupported != null ? FindingStatus.UNSUPPORTED
                    : assessmentIncomplete || unmappedSources.contains(source.id())
                            ? FindingStatus.UNVERIFIED : FindingStatus.SUPPORTED;
            List<String> evidence = evidenceBySource.getOrDefault(source.id(), List.of());
            String capabilityId = unsupported == null ? catalog.forRequirement(source).id()
                    : evidence.stream().filter(item -> item.startsWith("catalog-rule:"))
                            .map(item -> item.substring("catalog-rule:".length())).findFirst().orElse(null);
            String explanation = unsupported != null ? unsupported
                    : status == FindingStatus.UNVERIFIED ? unmappedSources.contains(source.id())
                            ? "No acceptance criterion or generated plan element verifies this requirement."
                            : "The current setup could not verify this requirement."
                    : "Mapped to a verified generated-app capability and candidate acceptance criteria.";
            findings.add(new Finding(source.id(), redact(source.description()), status,
                    capabilityId, explanation, evidence));
        }
        if (candidatePlan != null && !candidatePlan.blockers().isEmpty()) {
            for (String blocker : candidatePlan.blockers()) findings.add(new Finding(
                    "plan:blocker", "Validated implementation plan", FindingStatus.UNVERIFIED, null,
                    redact(blocker), List.of()));
        }
        for (EnvironmentCheck check : environmentChecks) {
            if (!"PASS".equals(check.status())) findings.add(new Finding("environment:" + safeId(check.name()),
                    check.name(), FindingStatus.UNVERIFIED, null, check.summary(), List.of()));
        }
        blockers = new ArrayList<>(new LinkedHashSet<>(blockers));
        String summary = ready
                ? "Pre-flight passed. Every confirmed requirement has a supported implementation and verification path."
                : "Sorry, this app is not deliverable with the current setup yet. See the pre-flight findings for the blockers.";
        PreflightReport report = new PreflightReport("1.0", runId.toString(), snapshot.version(), catalog.version(),
                ready ? Decision.READY : Decision.NOT_DELIVERABLE, summary, blockers, findings, environmentChecks,
                Instant.now().toString());
        store.save(runId, snapshot.version(), report, candidatePlan);
        if (!ready) return new StageResult(false, summary, null, "E8 pre-flight found unsupported or unverified requirements.",
                StageDisposition.NOT_DELIVERABLE);
        return new StageResult(true, summary, null, null);
    }

    private Snapshot loadSnapshot(UUID runId) {
        List<Map<String,Object>> rows = db.queryForList("""
                SELECT run.version AS "version", snapshot.draft_json AS "draftJson"
                FROM generation_run run
                JOIN confirmed_submission submission ON submission.session_id=run.session_id AND submission.version=run.version
                JOIN requirement_snapshot snapshot ON snapshot.session_id=run.session_id AND snapshot.version=run.version
                WHERE run.id=?
                """, runId.toString());
        if (rows.isEmpty()) throw ApplicationFailure.newNonRetryableFailure(
                "Pre-flight could not find the confirmed requirements snapshot for this run.", "ConfirmedSnapshotMissing");
        try {
            return new Snapshot(((Number) rows.getFirst().get("version")).intValue(),
                    json.readValue((String) rows.getFirst().get("draftJson"), dev.softwarefactory.requirements.RequirementDraft.class));
        } catch (Exception error) {
            throw ApplicationFailure.newNonRetryableFailure("Pre-flight could not read the confirmed requirements snapshot.",
                    "ConfirmedSnapshotInvalid");
        }
    }

    private List<String> requirementEvidence(dev.softwarefactory.requirements.RequirementDraft draft,
            ImplementationPlan plan, SourceRequirement source) {
        List<String> evidence = new ArrayList<>();
        String sourceId = source.id();
        safe(plan.acceptanceCriteria()).stream()
                .filter(criterion -> safe(criterion.sourceRequirementIds()).contains(sourceId))
                .map(criterion -> "acceptance-criterion:" + criterion.id()).forEach(evidence::add);
        if ("app:name".equals(sourceId) && plan.appName().equals(draft.appName())) evidence.add("plan.appName");
        if ("app:purpose".equals(sourceId) && plan.purpose().equals(draft.purpose())) evidence.add("plan.purpose");
        if (sourceId.startsWith("entity:")) {
            safe(plan.entities()).stream().filter(entity -> safe(entity.sourceRequirementIds()).contains(sourceId))
                    .map(entity -> "plan.entities:" + entity.name()).forEach(evidence::add);
        } else if (sourceId.startsWith("field:")) {
            safe(plan.entities()).forEach(entity -> safe(entity.fields()).stream()
                    .filter(field -> safe(field.sourceRequirementIds()).contains(sourceId))
                    .map(field -> "plan.entities:" + entity.name() + ".fields:" + field.name()).forEach(evidence::add));
        }
        safe(plan.apiOperations()).stream().filter(operation -> safe(operation.sourceRequirementIds()).contains(sourceId))
                .map(operation -> "plan.api:" + operation.method() + " " + operation.path()).forEach(evidence::add);
        safe(plan.pages()).stream().filter(page -> safe(page.sourceRequirementIds()).contains(sourceId))
                .map(page -> "plan.pages:" + page.name()).forEach(evidence::add);
        safe(plan.assumptions()).stream().filter(assumption -> safe(assumption.sourceRequirementIds()).contains(sourceId))
                .map(assumption -> "plan.assumptions:" + assumption.statement()).forEach(evidence::add);
        if (!evidence.isEmpty()) evidence.add("capability:" + catalog.forRequirement(source).id());
        return List.copyOf(new LinkedHashSet<>(evidence));
    }

    private List<String> merge(List<String> first, List<String> second) {
        LinkedHashSet<String> values = new LinkedHashSet<>(safe(first));
        values.addAll(safe(second));
        return List.copyOf(values);
    }

    private List<SourceRequirement> fallbackSources(dev.softwarefactory.requirements.RequirementDraft draft) {
        LinkedHashMap<String,String> values = new LinkedHashMap<>();
        add(values, "app:name", draft.appName()); add(values, "app:purpose", draft.purpose());
        for (String user : safe(draft.users())) add(values, "user:" + user, "User: " + user);
        for (var entity : safe(draft.entities())) {
            if (entity == null || entity.name() == null) continue;
            add(values, "entity:" + entity.name(), "Entity: " + entity.name());
            for (var field : safe(entity.fields())) if (field != null && field.name() != null)
                add(values, "field:" + entity.name() + "." + field.name(), "Field " + entity.name() + "." + field.name());
        }
        for (String feature : safe(draft.features())) add(values, "feature:" + feature, "Feature: " + feature);
        for (String screen : safe(draft.screens())) add(values, "screen:" + screen, "Screen: " + screen);
        for (String constraint : safe(draft.constraints())) add(values, "constraint:" + constraint, "Constraint: " + constraint);
        for (String assumption : safe(draft.assumptions())) add(values, "assumption:" + assumption, "Confirmed assumption: " + assumption);
        return values.entrySet().stream().map(entry -> new SourceRequirement(entry.getKey(), entry.getValue())).toList();
    }

    private void add(Map<String,String> values, String id, String description) {
        if (description != null && !description.isBlank()) values.putIfAbsent(id, description);
    }

    private String safeId(String value) { return value.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-"); }
    private String redact(String value) {
        if (value == null || value.isBlank()) return "The requirement could not be verified.";
        String sanitized = value.replaceAll("(?i)(api[_ -]?key|token|password)\\s*[:=]\\s*[^ ,;]+", "$1=[redacted]");
        return sanitized.substring(0, Math.min(800, sanitized.length()));
    }
    private <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }
    private record Snapshot(int version, dev.softwarefactory.requirements.RequirementDraft requirements) {}
}
