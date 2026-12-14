package dev.softwarefactory.backend;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Enforces the backend agent's write boundary and the plan-to-source contract before files reach disk. */
@Component
public class BackendSourceValidator {
    public static final String MIGRATION = "backend/src/main/resources/db/migration/V1__generated_schema.sql";
    private static final String JAVA_ROOT = "backend/src/main/java/generated/app/";
    private static final Pattern MIGRATION_PATH = Pattern.compile("backend/src/main/resources/db/migration/V[1-9][0-9]*__[A-Za-z0-9._-]+\\.sql");
    private static final Pattern API_KEY = Pattern.compile("sk-[A-Za-z0-9_-]{20,}");
    private static final Pattern AWS_KEY = Pattern.compile("AKIA[0-9A-Z]{16}");
    private static final Pattern GITHUB_KEY = Pattern.compile("gh[pousr]_[A-Za-z0-9]{30,}");
    private static final Pattern PRIVATE_KEY = Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----");
    private static final Pattern SERVICE_STARTUP_CONFIGURATION = Pattern.compile(
            "(?m)@(?:Configuration|Bean)\\b|\\b(?:ApplicationRunner|CommandLineRunner)\\b");
    private static final Pattern FIELD_ANNOTATION = Pattern.compile("@(?:NotNull|NotBlank|NotEmpty|Positive|PositiveOrZero|Email|Size)\\b"
            + "(?:\\s*\\([^)]*\\))?(?:\\s*@[A-Za-z_$][\\w.$]*(?:\\s*\\([^)]*\\))?)*"
            + "\\s+[A-Za-z_$][\\w.$<>?,\\[\\]]*\\s+");
    private static final Pattern MAPPING = Pattern.compile("@(Get|Post|Put|Patch|Delete)Mapping\\b(?:\\s*\\(([^)]*)\\))?");
    private static final Pattern REQUEST_MAPPING = Pattern.compile("@RequestMapping\\b(?:\\s*\\(([^)]*)\\))?");
    private static final Pattern MAPPING_PATH = Pattern.compile(
            "(?:^\\s*[\"']([^\"']*)[\"']|\\b(?:value|path)\\s*=\\s*[\"']([^\"']*)[\"'])");

    public List<BackendGeneration.GeneratedFile> validateDelta(List<BackendGeneration.GeneratedFile> files) {
        if (files == null || files.isEmpty() || files.size() > 40) {
            throw new IllegalArgumentException("Backend agent must return between 1 and 40 source files.");
        }
        Set<String> paths = new HashSet<>();
        int total = 0;
        for (BackendGeneration.GeneratedFile file : files) {
            if (file == null || !safePath(file.path()) || file.contents() == null || file.contents().isBlank()) {
                throw new IllegalArgumentException("Backend agent returned an empty file or unsafe path.");
            }
            if (!file.path().startsWith(JAVA_ROOT)) {
                throw new IllegalArgumentException("Backend agent attempted to write outside assigned backend source paths: " + file.path());
            }
            if (!file.path().endsWith(".java")) {
                throw new IllegalArgumentException("Backend agent returned a non-Java file outside the migration path.");
            }
            if (file.path().startsWith(JAVA_ROOT) && file.path().contains("/src/test/")) {
                throw new IllegalArgumentException("Backend agent must not change authored test files.");
            }
            if (!paths.add(file.path())) throw new IllegalArgumentException("Backend agent returned a duplicate path: " + file.path());
            if (containsSecret(file.contents())) throw new IllegalArgumentException("Backend agent output contains a credential-like secret.");
            if (file.path().endsWith("Service.java") && SERVICE_STARTUP_CONFIGURATION.matcher(file.contents()).find()) {
                throw new IllegalArgumentException("Backend service source must not declare startup configuration or data-loader beans; the factory owns supported catalog initialization.");
            }
            total += file.contents().length();
            if (file.contents().length() > 150_000 || total > 1_500_000) {
                throw new IllegalArgumentException("Backend agent output exceeds the source size limit.");
            }
        }
        return List.copyOf(files);
    }

    public void validateComplete(ImplementationPlan plan, Map<String, String> generatedFiles) {
        if (plan == null || generatedFiles == null || generatedFiles.isEmpty()) {
            throw new IllegalArgumentException("Backend source validation requires a plan and generated files.");
        }
        List<String> actualMappings = new java.util.ArrayList<>();
        for (Map.Entry<String, String> entry : generatedFiles.entrySet()) {
            if (!safePath(entry.getKey()) || (!entry.getKey().startsWith(JAVA_ROOT) && !isMigrationPath(entry.getKey()))) {
                throw new IllegalArgumentException("Generated backend manifest contains a path outside the assigned boundary.");
            }
            if (containsSecret(entry.getValue())) throw new IllegalArgumentException("Generated backend contains a credential-like secret.");
            if (entry.getKey().endsWith("Controller.java")) {
                Matcher classMapping = REQUEST_MAPPING.matcher(entry.getValue());
                String prefix = classMapping.find() ? mappingPath(classMapping.group(1)) : "";
                var mappings = MAPPING.matcher(entry.getValue());
                while (mappings.find()) {
                    String route = combinePath(prefix, mappingPath(mappings.group(2)));
                    actualMappings.add(mappings.group(1).toUpperCase(Locale.ROOT) + " " + route);
                }
            }
        }
        String migration = generatedFiles.entrySet().stream().filter(entry -> isMigrationPath(entry.getKey()))
                .map(Map.Entry::getValue).collect(java.util.stream.Collectors.joining("\n"));
        if (migration.isBlank()) throw new IllegalArgumentException("Generated backend is missing its versioned schema migration.");
        String migrationLower = migration.toLowerCase(Locale.ROOT);
        for (PlannedEntity entity : plan.entities()) {
            String className = BackendNames.className(entity.name());
            String packagePath = JAVA_ROOT + BackendNames.packageName(entity.name()) + "/";
            requireClass(generatedFiles, packagePath + className + ".java", className, "entity");
            requireClass(generatedFiles, packagePath + className + "Request.java", className + "Request", "validated request DTO");
            requireClass(generatedFiles, packagePath + className + "Repository.java", className + "Repository", "repository");
            requireClass(generatedFiles, packagePath + className + "Service.java", className + "Service", "service");
            String controller = requireClass(generatedFiles, packagePath + className + "Controller.java", className + "Controller", "controller");
            String table = BackendNames.tableName(entity.name()).toLowerCase(Locale.ROOT);
            if (!Pattern.compile("(?is)create\\s+table\\s+(?:if\\s+not\\s+exists\\s+)?" + Pattern.quote(table) + "\\s*\\(")
                    .matcher(migration).find()) {
                throw new IllegalArgumentException("The schema migration is missing the planned " + entity.name() + " table.");
            }
            if (entity.fields() == null) throw new IllegalArgumentException("Plan fields are missing for " + entity.name() + ".");
            for (PlannedField field : entity.fields()) {
                String column = BackendNames.columnName(field.name()).toLowerCase(Locale.ROOT);
                if (!Pattern.compile("(?is)\\b" + Pattern.quote(column) + "\\b").matcher(migrationLower).find()) {
                    throw new IllegalArgumentException("The schema migration is missing field '" + field.name() + "'.");
                }
                String request = generatedFiles.get(packagePath + className + "Request.java");
                if (!Pattern.compile("(?is)@JsonProperty\\s*\\(\\s*[\"']" + Pattern.quote(field.name()) + "[\"']\\s*\\)")
                        .matcher(request).find()) {
                    throw new IllegalArgumentException("Request DTO does not preserve the API field name '" + field.name() + "'.");
                }
                String javaField = BackendNames.fieldName(field.name());
                Matcher annotatedField = FIELD_ANNOTATION.matcher(request);
                boolean constrained = false;
                while (annotatedField.find()) {
                    int declarationEnd = request.indexOf(',', annotatedField.end());
                    if (declarationEnd < 0) declarationEnd = request.indexOf(')', annotatedField.end());
                    if (declarationEnd < 0) declarationEnd = request.length();
                    String declaration = request.substring(annotatedField.end(), declarationEnd);
                    if (Pattern.compile("\\b" + Pattern.quote(javaField) + "\\b").matcher(declaration).find()) {
                        constrained = true;
                        break;
                    }
                }
                if (!field.optional() && !constrained) {
                    throw new IllegalArgumentException("Request DTO must validate planned input field '" + field.name() + "'.");
                }
            }
        }

        Map<String, Long> actualMappingCounts = actualMappings.stream()
                .collect(java.util.stream.Collectors.groupingBy(java.util.function.Function.identity(), java.util.stream.Collectors.counting()));
        Map<String, Long> plannedMappingCounts = plan.apiOperations().stream()
                .map(operation -> operation.method().toUpperCase(Locale.ROOT) + " " + operation.path())
                .collect(java.util.stream.Collectors.groupingBy(java.util.function.Function.identity(), java.util.stream.Collectors.counting()));
        if (!actualMappingCounts.equals(plannedMappingCounts)) {
            throw new IllegalArgumentException("Generated controller mappings must exactly match the planned API operations.");
        }

        String advicePath = JAVA_ROOT + "ApiExceptionHandler.java";
        String advice = generatedFiles.get(advicePath);
        if (advice == null || !advice.contains("@RestControllerAdvice")
                || !advice.contains("MethodArgumentNotValidException")) {
            throw new IllegalArgumentException("Generated backend needs a consistent validation error handler.");
        }
        boolean hasMutation = plan.apiOperations().stream()
                .anyMatch(operation -> Set.of("POST", "PUT", "PATCH").contains(operation.method().toUpperCase(Locale.ROOT)));
        if (hasMutation && generatedFiles.entrySet().stream()
                .filter(entry -> entry.getKey().endsWith("Controller.java"))
                .noneMatch(entry -> entry.getValue().contains("@Valid"))) {
            throw new IllegalArgumentException("Generated mutation endpoints must validate request bodies with @Valid.");
        }
    }

    public Map<String, String> merge(Map<String, String> previous, List<BackendGeneration.GeneratedFile> delta) {
        var merged = new java.util.LinkedHashMap<String, String>();
        if (previous != null) merged.putAll(previous);
        for (BackendGeneration.GeneratedFile file : validateDelta(delta)) merged.put(file.path(), file.contents());
        return Map.copyOf(merged);
    }

    public static boolean isMigrationPath(String path) {
        return path != null && MIGRATION_PATH.matcher(path).matches();
    }

    private String requireClass(Map<String, String> files, String path, String className, String role) {
        String source = files.get(path);
        if (source == null || !Pattern.compile("\\b(?:class|record)\\s+" + Pattern.quote(className) + "\\b").matcher(source).find()) {
            throw new IllegalArgumentException("Backend agent did not generate the required " + role + " for " + className + ".");
        }
        return source;
    }

    private String combinePath(String prefix, String suffix) {
        String base = prefix == null ? "" : prefix.trim();
        String relative = suffix == null ? "" : suffix.trim();
        if (base.isEmpty()) return relative.isEmpty() ? "/" : ensureLeadingSlash(relative);
        if (relative.isEmpty() || "/".equals(relative)) return ensureLeadingSlash(base);
        return ensureLeadingSlash(base.replaceAll("/+$", "") + "/" + relative.replaceAll("^/+", ""));
    }

    private String mappingPath(String arguments) {
        if (arguments == null) return "";
        Matcher path = MAPPING_PATH.matcher(arguments);
        if (!path.find()) return "";
        return path.group(1) == null ? path.group(2) : path.group(1);
    }

    private String ensureLeadingSlash(String path) {
        return path.startsWith("/") ? path : "/" + path;
    }

    private boolean safePath(String path) {
        if (path == null || path.isBlank() || path.startsWith("/") || path.contains("\\") || path.contains(":") || path.contains("\u0000")) return false;
        for (String segment : path.split("/", -1)) if (segment.isBlank() || segment.equals(".") || segment.equals("..")) return false;
        return true;
    }

    private boolean containsSecret(String source) {
        return source == null || API_KEY.matcher(source).find() || AWS_KEY.matcher(source).find()
                || GITHUB_KEY.matcher(source).find() || PRIVATE_KEY.matcher(source).find();
    }
}
