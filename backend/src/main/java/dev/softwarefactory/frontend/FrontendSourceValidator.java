package dev.softwarefactory.frontend;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Keeps frontend generation inside production source and checks its plan/API coverage before build. */
@Component
public class FrontendSourceValidator {
    public static final String API_CLIENT = "frontend/src/api.js";
    public static final Set<String> FACTORY_OWNED_PATHS = Set.of(API_CLIENT, "frontend/src/crudConfig.js",
            "frontend/src/CrudWorkspace.jsx", "frontend/src/CrudWorkspace.css");
    private static final String FRONTEND_ROOT = "frontend/src/";
    private static final Pattern API_KEY = Pattern.compile("sk-[A-Za-z0-9_-]{20,}");
    private static final Pattern AWS_KEY = Pattern.compile("AKIA[0-9A-Z]{16}");
    private static final Pattern GITHUB_KEY = Pattern.compile("gh[pousr]_[A-Za-z0-9]{30,}");
    private static final Pattern PRIVATE_KEY = Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----");
    private static final Pattern SOURCE_EXTENSION = Pattern.compile(".*\\.(js|jsx|ts|tsx|css)$");

    public List<FrontendGeneration.GeneratedFile> validateDelta(List<FrontendGeneration.GeneratedFile> files) {
        if (files == null || files.isEmpty() || files.size() > 60) {
            throw new IllegalArgumentException("Frontend agent must return between 1 and 60 production source files.");
        }
        Set<String> paths = new HashSet<>();
        int total = 0;
        for (FrontendGeneration.GeneratedFile file : files) {
            if (file == null || !safePath(file.path()) || file.contents() == null || file.contents().isBlank()) {
                throw new IllegalArgumentException("Frontend agent returned an empty file or unsafe path.");
            }
            if (!file.path().startsWith(FRONTEND_ROOT) || !SOURCE_EXTENSION.matcher(file.path()).matches()
                    || FACTORY_OWNED_PATHS.contains(file.path()) || file.path().equals("frontend/src/main.jsx")
                    || isTestPath(file.path())) {
                throw new IllegalArgumentException("Frontend agent attempted to write outside its assigned production source paths: " + file.path());
            }
            if (!paths.add(file.path())) throw new IllegalArgumentException("Frontend agent returned a duplicate path: " + file.path());
            if (containsSecret(file.contents())) throw new IllegalArgumentException("Frontend agent output contains a credential-like secret.");
            total += file.contents().length();
            if (file.contents().length() > 200_000 || total > 2_000_000) {
                throw new IllegalArgumentException("Frontend agent output exceeds the source size limit.");
            }
        }
        return List.copyOf(files);
    }

    public Map<String, String> merge(Map<String, String> previous, List<FrontendGeneration.GeneratedFile> delta) {
        var merged = new java.util.LinkedHashMap<String, String>();
        if (previous != null) merged.putAll(previous);
        for (FrontendGeneration.GeneratedFile file : validateDelta(delta)) merged.put(file.path(), file.contents());
        return Map.copyOf(merged);
    }

    public void validateComplete(ImplementationPlan plan, Map<String, String> generatedFiles,
            Map<String, String> agentFiles, String expectedApiClient, Map<String, String> expectedFactoryFiles) {
        if (plan == null || generatedFiles == null || agentFiles == null || generatedFiles.isEmpty() || agentFiles.isEmpty()) {
            throw new IllegalArgumentException("Frontend source validation requires generated files and a validated plan.");
        }
        if (!expectedApiClient.equals(generatedFiles.get(API_CLIENT))) {
            throw new IllegalArgumentException("Frontend API client differs from the shared OpenAPI contract.");
        }
        if (expectedFactoryFiles == null || !expectedFactoryFiles.keySet().containsAll(FACTORY_OWNED_PATHS)
                || !expectedFactoryFiles.entrySet().stream().allMatch(entry -> entry.getValue().equals(generatedFiles.get(entry.getKey())))) {
            throw new IllegalArgumentException("Factory-owned CRUD screens differ from the validated plan and API contract.");
        }
        if (!generatedFiles.containsKey("frontend/src/App.jsx")) {
            throw new IllegalArgumentException("Frontend agent must generate frontend/src/App.jsx.");
        }
        String source = String.join("\n", agentFiles.values());
        String app = generatedFiles.get("frontend/src/App.jsx");
        String lowerApp = app.toLowerCase(Locale.ROOT);
        if (!lowerApp.contains("crudworkspace") || !lowerApp.contains("app_config.pages")) {
            throw new IllegalArgumentException("Generated app must render planned pages and compose the factory CRUD workspace.");
        }
        if (!Pattern.compile("(?s)<h[2-6][^>]*>\\s*\\{\\s*page\\.name\\s*}\\s*</h[2-6]>")
                .matcher(lowerApp).find()) {
            throw new IllegalArgumentException("Generated app must show each planned page name as a visible heading.");
        }
        if (!lowerApp.contains("<main") || !lowerApp.contains("<h1")) {
            throw new IllegalArgumentException("Generated app shell must provide a main landmark and a top-level heading.");
        }
        String scaffold = expectedFactoryFiles.get("frontend/src/CrudWorkspace.jsx");
        String css = expectedFactoryFiles.get("frontend/src/CrudWorkspace.css");
        String configuration = expectedFactoryFiles.get("frontend/src/crudConfig.js");
        for (ImplementationPlan.Page page : plan.pages()) {
            if (!configuration.toLowerCase(Locale.ROOT).contains(page.name().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Generated frontend does not contain planned page '" + page.name() + "'.");
            }
        }
        for (ApiOperation operation : plan.apiOperations()) {
            if (!configuration.contains("\"method\":\"" + operation.method().toUpperCase(Locale.ROOT) + "\"")
                    || !configuration.contains("\"path\":\"" + operation.path() + "\"")) {
                throw new IllegalArgumentException("Generated frontend does not call planned API operation '"
                        + operation.method() + " " + operation.path() + "'.");
            }
        }
        String lowerScaffold = scaffold.toLowerCase(Locale.ROOT);
        if (!lowerScaffold.contains("loading")) throw new IllegalArgumentException("Generated frontend needs a loading state.");
        if (!lowerScaffold.contains("empty") && !lowerScaffold.matches("(?s).*(no [a-z]+ (yet|found|added)|nothing here).*")) {
            throw new IllegalArgumentException("Generated frontend needs an empty state.");
        }
        if (!lowerScaffold.contains("error")) throw new IllegalArgumentException("Generated frontend needs an error state.");
        if (!lowerScaffold.contains("validation") && !lowerScaffold.contains("fielderrors") && !lowerScaffold.contains("aria-invalid")) {
            throw new IllegalArgumentException("Generated frontend needs a visible field-validation state.");
        }
        boolean deletes = plan.apiOperations().stream().anyMatch(operation -> operation.method().equalsIgnoreCase("DELETE"));
        if (deletes && !lowerScaffold.contains("confirm")) {
            throw new IllegalArgumentException("Generated frontend must confirm destructive delete actions.");
        }
        if (!lowerScaffold.contains("<label") && !lowerScaffold.contains("aria-label") && !lowerScaffold.contains("aria-labelledby")) {
            throw new IllegalArgumentException("Generated frontend form controls need accessible labels.");
        }
        if (!css.toLowerCase(Locale.ROOT).contains("@media") && !css.toLowerCase(Locale.ROOT).contains("max-width")) {
            throw new IllegalArgumentException("Generated frontend needs responsive styles for narrow screens.");
        }
        if (containsSecret(source)) throw new IllegalArgumentException("Generated frontend contains a credential-like secret.");
        if (containsSecret(String.join("\n", expectedFactoryFiles.values()))) {
            throw new IllegalArgumentException("Factory-generated frontend contains a credential-like secret.");
        }
    }

    public boolean isTestPath(String path) {
        if (path == null) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.contains("/__tests__/") || lower.contains("/test/") || lower.endsWith(".test.js")
                || lower.endsWith(".test.jsx") || lower.endsWith(".test.ts") || lower.endsWith(".test.tsx")
                || lower.endsWith(".spec.js") || lower.endsWith(".spec.jsx") || lower.endsWith(".spec.ts")
                || lower.endsWith(".spec.tsx");
    }

    private boolean safePath(String path) {
        if (path == null || path.isBlank() || path.startsWith("/") || path.contains("\\") || path.contains(":")
                || path.contains("\u0000")) return false;
        for (String segment : path.split("/", -1)) if (segment.isBlank() || segment.equals(".") || segment.equals("..")) return false;
        return true;
    }

    private boolean containsSecret(String source) {
        return source == null || API_KEY.matcher(source).find() || AWS_KEY.matcher(source).find()
                || GITHUB_KEY.matcher(source).find() || PRIVATE_KEY.matcher(source).find();
    }
}
