package dev.softwarefactory.planning;

import com.fasterxml.jackson.databind.JsonNode;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.requirements.RequirementDraft;
import java.util.List;
import java.util.regex.Pattern;

/** Identifies confirmed one-page search/selector apps whose backend is a read-only catalog. */
public final class ReadOnlyCollectionPlanClassifier {
    private static final Pattern SEARCH_OR_SELECTOR = Pattern.compile(
            "(?i)\\b(search|lookup|recommend(?:ation|ations)?|match(?:ing|es)?|rank(?:ed|ing)?|select(?:ion|or)?|choose)\\b");
    private static final Pattern RECORD_MANAGEMENT = Pattern.compile(
            "(?i)\\b(create|add|save|edit|update|delete|manage|track|log|record|archive)\\b");

    private ReadOnlyCollectionPlanClassifier() {}

    /** User-confirmed requirements decide intent; model-authored criteria and routes cannot redefine it. */
    public static boolean matches(RequirementDraft draft, ImplementationPlan plan) {
        if (draft == null || plan == null || !hasSinglePageAndEntity(plan)) return false;
        if (draft.screens() != null && draft.screens().size() > 1) return false;
        String confirmedText = String.join(" ", safe(draft.purpose()), join(draft.features()), join(draft.screens()));
        return isSearchOrSelector(confirmedText) && !RECORD_MANAGEMENT.matcher(confirmedText).find();
    }

    /** Classifies an already validated plan for downstream generators and quality checks. */
    public static boolean matches(ImplementationPlan plan) {
        if (plan == null || !hasSinglePageAndEntity(plan) || plan.apiOperations() == null
                || plan.apiOperations().size() != 1) return false;
        ApiOperation operation = plan.apiOperations().getFirst();
        if (operation == null || !"GET".equalsIgnoreCase(operation.method()) || hasPathParameter(operation.path())) return false;
        var page = plan.pages().getFirst();
        return isSearchOrSelector(safe(page.name()) + " " + safe(page.description()));
    }

    /** Classifies persisted plan JSON, including the route shape, for integration and runtime checks. */
    public static boolean matches(JsonNode plan) {
        if (plan == null || !plan.path("pages").isArray() || plan.path("pages").size() != 1
                || !plan.path("entities").isArray() || plan.path("entities").size() != 1
                || !plan.path("apiOperations").isArray() || plan.path("apiOperations").size() != 1) return false;
        JsonNode page = plan.path("pages").get(0);
        JsonNode operation = plan.path("apiOperations").get(0);
        if (!"GET".equalsIgnoreCase(operation.path("method").asText())
                || hasPathParameter(operation.path("path").asText())) return false;
        return isSearchOrSelector(page.path("name").asText() + " " + page.path("description").asText());
    }

    private static boolean hasSinglePageAndEntity(ImplementationPlan plan) {
        return plan.pages() != null && plan.pages().size() == 1
                && plan.entities() != null && plan.entities().size() == 1;
    }

    private static boolean isSearchOrSelector(String value) {
        return SEARCH_OR_SELECTOR.matcher(value == null ? "" : value).find();
    }

    private static boolean hasPathParameter(String path) {
        return path == null || path.contains("{");
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String join(List<String> values) {
        return values == null ? "" : String.join(" ", values);
    }
}
