package dev.softwarefactory.backend;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import org.springframework.stereotype.Component;

/** Normalizes Jakarta validation imports in agent-produced Java before compilation. */
@Component
public class BackendSourceNormalizer {
    private static final Pattern VALIDATION_ANNOTATION = Pattern.compile("@Valid\\b");
    private static final Pattern PACKAGE_LINE = Pattern.compile("(?m)^package [^;]+;\\s*");
    private static final Pattern CLASS_REQUEST_MAPPING = Pattern.compile("@RequestMapping\\b(?:\\s*\\([^)]*\\))?");
    private static final Pattern CONTROLLER_MAPPING = Pattern.compile("@(Get|Post|Put|Patch|Delete)Mapping\\b(?:\\s*\\(([^)]*)\\))?");
    private static final Pattern PATH_VARIABLE_ANNOTATION = Pattern.compile("@PathVariable(?:\\s*\\([^)]*\\))?");
    private static final Pattern REQUIRED_ARGS_CONSTRUCTOR = Pattern.compile("(?m)^[\\t ]*@(?:lombok\\.)?RequiredArgsConstructor\\b[^\\r\\n]*\\R?");
    private static final Pattern REQUIRED_ARGS_IMPORT = Pattern.compile(
            "(?m)^[\\t ]*import\\s+(?:lombok\\.RequiredArgsConstructor|lombok\\.\\*)\\s*;\\s*\\R?");
    private static final Pattern CLASS_DECLARATION = Pattern.compile("\\bclass\\s+([A-Za-z_$][\\w$]*)\\s*\\{");
    private static final Pattern FINAL_FIELD = Pattern.compile(
            "(?m)^[\\t ]*private\\s+final\\s+([\\w.$<>?, \\[\\]]+)\\s+([A-Za-z_$][\\w$]*)\\s*;");
    private static final Pattern NAMED_MAPPING_PATH = Pattern.compile("(\\b(?:value|path)\\s*=\\s*)(\"[^\"]*\"|'[^']*')");
    private static final Pattern POSITIONAL_MAPPING_PATH = Pattern.compile("^\\s*(\"[^\"]*\"|'[^']*')");
    private static final Pattern BOOLEAN_RETURN_OR_THROW = Pattern.compile(
            "(?m)^(\\h*)return\\s+(.+?)\\s*\\|\\|\\s*throw\\s+new\\s+([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*)\\((.*)\\);\\h*$");
    private static final Pattern RESPONSE_UPDATE_TERNARY = Pattern.compile(
            "(?m)^(\\h*)return\\s+ResponseEntity\\.ok\\(([\\w$]+\\.update\\(([^()]*)\\))\\s*\\?\\s*"
                    + "([\\w$]+\\.findById\\(([^()]*)\\))\\s*:\\s*ResponseEntity\\.notFound\\(\\)\\.build\\(\\)\\);\\h*$");

    public BackendGeneration.GeneratedFile normalize(BackendGeneration.GeneratedFile file) {
        return normalize(file, null);
    }

    public BackendGeneration.GeneratedFile normalize(BackendGeneration.GeneratedFile file, ImplementationPlan plan) {
        if (file == null || file.contents() == null || !file.path().endsWith(".java")) return file;
        String source = normalizeRequiredArgsConstructor(normalizeControllerRoutes(file, plan))
                .replace("javax.validation.", "jakarta.validation.");
        if (VALIDATION_ANNOTATION.matcher(source).find()
                && !source.contains("import jakarta.validation.Valid;")
                && !source.contains("jakarta.validation.Valid")) {
            var matcher = PACKAGE_LINE.matcher(source);
            if (matcher.find()) source = matcher.replaceFirst(matcher.group() + "\nimport jakarta.validation.Valid;\n");
        }
        Matcher conditionalThrow = BOOLEAN_RETURN_OR_THROW.matcher(source);
        StringBuilder normalized = new StringBuilder();
        while (conditionalThrow.find()) {
            String indent = conditionalThrow.group(1);
            String replacement = indent + "if (!(" + conditionalThrow.group(2) + ")) {\n"
                    + indent + "    throw new " + conditionalThrow.group(3) + "(" + conditionalThrow.group(4) + ");\n"
                    + indent + "}\n" + indent + "return true;";
            conditionalThrow.appendReplacement(normalized, Matcher.quoteReplacement(replacement));
        }
        conditionalThrow.appendTail(normalized);
        if (!normalized.isEmpty()) source = normalized.toString();
        Matcher responseUpdate = RESPONSE_UPDATE_TERNARY.matcher(source);
        normalized.setLength(0);
        while (responseUpdate.find()) {
            String indent = responseUpdate.group(1);
            String replacement = indent + "if (!" + responseUpdate.group(2) + ") {\n"
                    + indent + "    return ResponseEntity.notFound().build();\n"
                    + indent + "}\n" + indent + "return ResponseEntity.ok(" + responseUpdate.group(4) + ");";
            responseUpdate.appendReplacement(normalized, Matcher.quoteReplacement(replacement));
        }
        responseUpdate.appendTail(normalized);
        if (!normalized.isEmpty()) source = normalized.toString();
        return new BackendGeneration.GeneratedFile(file.path(), source);
    }

    private String normalizeControllerRoutes(BackendGeneration.GeneratedFile file, ImplementationPlan plan) {
        if (plan == null || !file.path().endsWith("Controller.java")) return file.contents();
        String filename = file.path().substring(file.path().lastIndexOf('/') + 1);
        String entityName = plan.entities().stream().map(ImplementationPlan.PlannedEntity::name)
                .filter(name -> (BackendNames.className(name) + "Controller.java").equals(filename)).findFirst().orElse(null);
        if (entityName == null) return file.contents();

        List<ApiOperation> operations = plan.apiOperations().stream().filter(operation -> operation.entity().equals(entityName)).toList();
        String source = CLASS_REQUEST_MAPPING.matcher(file.contents()).replaceFirst("@RequestMapping");
        String itemPath = operations.stream().map(ApiOperation::path).filter(path -> path.contains("{")).findFirst().orElse(null);
        String pathVariable = itemPath == null ? null : itemPath.substring(itemPath.indexOf('{') + 1, itemPath.indexOf('}'));
        Matcher mappings = CONTROLLER_MAPPING.matcher(source);
        StringBuffer normalized = new StringBuffer();
        Map<String, Integer> methodOrdinals = new HashMap<>();
        while (mappings.find()) {
            String method = mappings.group(1).toUpperCase(Locale.ROOT);
            List<ApiOperation> candidates = operations.stream()
                    .filter(operation -> operation.method().equalsIgnoreCase(method)).toList();
            if (candidates.isEmpty()) continue;

            String arguments = mappings.group(2);
            boolean itemHint = arguments != null && arguments.contains("{");
            List<ApiOperation> itemCandidates = candidates.stream().filter(operation -> operation.path().contains("{")).toList();
            List<ApiOperation> collectionCandidates = candidates.stream().filter(operation -> !operation.path().contains("{")).toList();
            int ordinal = methodOrdinals.getOrDefault(method, 0);
            ApiOperation operation;
            if (itemHint && !itemCandidates.isEmpty()) operation = itemCandidates.getFirst();
            else if (!itemHint && !collectionCandidates.isEmpty()) operation = collectionCandidates.getFirst();
            else operation = candidates.get(Math.min(ordinal, candidates.size() - 1));
            methodOrdinals.put(method, ordinal + 1);
            String replacement = "@" + mappings.group(1) + "Mapping(" + mappingArguments(arguments, operation.path()) + ")";
            mappings.appendReplacement(normalized, Matcher.quoteReplacement(replacement));
        }
        mappings.appendTail(normalized);
        String normalizedSource = normalized.toString();
        if (pathVariable != null && !pathVariable.isBlank()) {
            normalizedSource = PATH_VARIABLE_ANNOTATION.matcher(normalizedSource)
                    .replaceAll(Matcher.quoteReplacement("@PathVariable(\"" + pathVariable + "\")"));
        }
        return normalizedSource;
    }

    private String normalizeRequiredArgsConstructor(String source) {
        Matcher annotation = REQUIRED_ARGS_CONSTRUCTOR.matcher(source);
        if (!annotation.find()) return source;
        String withoutAnnotation = REQUIRED_ARGS_IMPORT.matcher(annotation.replaceAll("")).replaceAll("");
        Matcher classDeclaration = CLASS_DECLARATION.matcher(withoutAnnotation);
        if (!classDeclaration.find()) return withoutAnnotation;
        String className = classDeclaration.group(1);
        if (Pattern.compile("\\b" + Pattern.quote(className) + "\\s*\\(").matcher(withoutAnnotation).find())
            return withoutAnnotation;

        Matcher fields = FINAL_FIELD.matcher(withoutAnnotation);
        List<String> parameters = new java.util.ArrayList<>();
        List<String> assignments = new java.util.ArrayList<>();
        while (fields.find()) {
            String type = fields.group(1).trim();
            String name = fields.group(2);
            parameters.add(type + " " + name);
            assignments.add("        this." + name + " = " + name + ";");
        }
        if (parameters.isEmpty()) return withoutAnnotation;

        StringBuilder constructor = new StringBuilder("\n    public ").append(className).append('(')
                .append(String.join(", ", parameters)).append(") {\n")
                .append(String.join("\n", assignments)).append("\n    }\n");
        return withoutAnnotation.substring(0, classDeclaration.end()) + constructor
                + withoutAnnotation.substring(classDeclaration.end());
    }

    private String mappingArguments(String arguments, String path) {
        if (arguments == null || arguments.isBlank()) return "\"" + path + "\"";
        Matcher named = NAMED_MAPPING_PATH.matcher(arguments);
        if (named.find()) return named.replaceFirst(Matcher.quoteReplacement(named.group(1) + "\"" + path + "\""));
        Matcher positional = POSITIONAL_MAPPING_PATH.matcher(arguments);
        if (positional.find()) return positional.replaceFirst(Matcher.quoteReplacement("\"" + path + "\""));
        return "value = \"" + path + "\", " + arguments.trim();
    }
}
