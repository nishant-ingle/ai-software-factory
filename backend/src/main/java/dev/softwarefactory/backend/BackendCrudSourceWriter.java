package dev.softwarefactory.backend;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/** Writes plan-bound entity and request types so generated repositories always share one Java contract. */
@Component
public class BackendCrudSourceWriter {
    public Map<String, String> create(ImplementationPlan plan) {
        if (plan == null || plan.entities() == null || plan.entities().isEmpty()) {
            throw new IllegalArgumentException("A validated implementation plan with entities is required.");
        }
        var files = new java.util.LinkedHashMap<String, String>();
        for (PlannedEntity entity : plan.entities()) {
            if (entity == null || entity.fields() == null || entity.fields().isEmpty()) {
                throw new IllegalArgumentException("Planned entity fields are required.");
            }
            String type = BackendNames.className(entity.name());
            String packageName = BackendNames.packageName(entity.name());
            String root = "backend/src/main/java/generated/app/" + packageName + "/";
            files.put(root + type + ".java", entitySource(entity, type, packageName));
            files.put(root + type + "Request.java", requestSource(entity, type, packageName));
            files.put(root + type + "NotFoundException.java", notFoundExceptionSource(entity, type, packageName));
        }
        return Map.copyOf(files);
    }

    public boolean ownsPath(ImplementationPlan plan, String path) {
        return create(plan).containsKey(path);
    }

    private String entitySource(PlannedEntity entity, String type, String packageName) {
        TreeSet<String> imports = imports(entity.fields());
        imports.add("com.fasterxml.jackson.annotation.JsonProperty");
        StringBuilder source = header(packageName, imports).append("public final class ").append(type).append(" {\n")
                .append("    @JsonProperty(\"id\")\n    private final Long id;\n");
        for (PlannedField field : entity.fields()) {
            source.append("    @JsonProperty(\"").append(javaString(field.name())).append("\")\n    private final ")
                    .append(BackendNames.javaType(field.type())).append(' ').append(BackendNames.fieldName(field.name())).append(";\n");
        }
        source.append("\n    public ").append(type).append("(Long id");
        for (PlannedField field : entity.fields()) source.append(", ").append(BackendNames.javaType(field.type()))
                .append(' ').append(BackendNames.fieldName(field.name()));
        source.append(") {\n        this.id = id;\n");
        for (PlannedField field : entity.fields()) {
            String name = BackendNames.fieldName(field.name());
            source.append("        this.").append(name).append(" = ").append(name).append(";\n");
        }
        source.append("    }\n\n    public Long getId() { return id; }\n");
        for (PlannedField field : entity.fields()) {
            String name = BackendNames.fieldName(field.name());
            source.append("    public ").append(BackendNames.javaType(field.type())).append(" get")
                    .append(BackendNames.className(field.name())).append("() { return ").append(name).append("; }\n");
        }
        return source.append("}\n").toString();
    }

    private String requestSource(PlannedEntity entity, String type, String packageName) {
        TreeSet<String> imports = imports(entity.fields());
        imports.add("com.fasterxml.jackson.annotation.JsonProperty");
        if (entity.fields().stream().anyMatch(field -> !field.optional())) imports.add("jakarta.validation.constraints.NotNull");
        StringBuilder source = header(packageName, imports).append("public record ").append(type).append("Request(\n");
        List<String> components = new ArrayList<>();
        for (PlannedField field : entity.fields()) {
            StringBuilder component = new StringBuilder("    ");
            if (!field.optional()) component.append("@NotNull ");
            component.append("@JsonProperty(\"").append(javaString(field.name())).append("\") ")
                    .append(BackendNames.javaType(field.type())).append(' ').append(BackendNames.fieldName(field.name()));
            components.add(component.toString());
        }
        return source.append(String.join(",\n", components)).append("\n) {}\n").toString();
    }

    private String notFoundExceptionSource(PlannedEntity entity, String type, String packageName) {
        return "package generated.app." + packageName + ";\n\n"
                + "import org.springframework.http.HttpStatus;\n"
                + "import org.springframework.web.server.ResponseStatusException;\n\n"
                + "public final class " + type + "NotFoundException extends ResponseStatusException {\n"
                + "    public " + type + "NotFoundException(long id) {\n"
                + "        super(HttpStatus.NOT_FOUND, \"" + javaString(entity.name())
                + " with id \" + id + \" was not found.\");\n"
                + "    }\n"
                + "}\n";
    }

    private TreeSet<String> imports(List<PlannedField> fields) {
        TreeSet<String> imports = new TreeSet<>();
        for (PlannedField field : fields) {
            switch (BackendNames.javaType(field.type())) {
                case "BigDecimal" -> imports.add("java.math.BigDecimal");
                case "LocalDate" -> imports.add("java.time.LocalDate");
                case "LocalDateTime" -> imports.add("java.time.LocalDateTime");
                case "UUID" -> imports.add("java.util.UUID");
                default -> { }
            }
        }
        return imports;
    }

    private StringBuilder header(String packageName, TreeSet<String> imports) {
        StringBuilder source = new StringBuilder("package generated.app.").append(packageName).append(";\n\n");
        for (String value : imports) source.append("import ").append(value).append(";\n");
        if (!imports.isEmpty()) source.append('\n');
        return source;
    }

    private String javaString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
