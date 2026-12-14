package dev.softwarefactory.backend;

import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Writes controller routes directly from the validated API contract. */
@Component
public class BackendControllerWriter {
    public String create(ImplementationPlan plan, PlannedEntity entity) {
        if (plan == null || entity == null || plan.apiOperations() == null) {
            throw new IllegalArgumentException("A validated plan and entity are required for its controller.");
        }
        String type = BackendNames.className(entity.name());
        String packageName = BackendNames.packageName(entity.name());
        List<ApiOperation> operations = plan.apiOperations().stream()
                .filter(operation -> operation != null && entity.name().equals(operation.entity())).toList();
        if (operations.isEmpty()) throw new IllegalArgumentException("The controller has no planned API operations.");
        StringBuilder source = new StringBuilder("package generated.app.").append(packageName).append(";\n\n")
                .append("import jakarta.validation.Valid;\n")
                .append("import java.util.List;\n")
                .append("import org.springframework.http.HttpStatus;\n")
                .append("import org.springframework.http.ResponseEntity;\n")
                .append("import org.springframework.web.bind.annotation.*;\n\n")
                .append("@RestController\npublic class ").append(type).append("Controller {\n")
                .append("    private final ").append(type).append("Service service;\n\n")
                .append("    public ").append(type).append("Controller(").append(type).append("Service service) { this.service = service; }\n\n");
        for (ApiOperation operation : operations) appendOperation(source, type, operation);
        return source.append("}\n").toString();
    }

    private void appendOperation(StringBuilder source, String type, ApiOperation operation) {
        String method = operation.method().toUpperCase(Locale.ROOT);
        String path = operation.path();
        String annotation = switch (method) {
            case "GET" -> "Get";
            case "POST" -> "Post";
            case "PUT" -> "Put";
            case "PATCH" -> "Patch";
            case "DELETE" -> "Delete";
            default -> throw new IllegalArgumentException("Unsupported planned controller method: " + method);
        };
        source.append("    @").append(annotation).append("Mapping(\"").append(javaString(path)).append("\")\n");
        boolean item = path.contains("{");
        String parameter = item ? pathVariable(path) : "";
        switch (method) {
            case "GET" -> {
                if (item) source.append("    public ResponseEntity<").append(type).append("> getById(@PathVariable(\"")
                        .append(parameter).append("\") long identifier) {\n")
                        .append("        return ResponseEntity.ok(service.findById(identifier));\n    }\n\n");
                else source.append("    public List<").append(type).append("> getAll() { return service.findAll(); }\n\n");
            }
            case "POST" -> source.append("    public ResponseEntity<").append(type).append("> create(@Valid @RequestBody ")
                    .append(type).append("Request request) {\n")
                    .append("        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));\n    }\n\n");
            case "PUT", "PATCH" -> {
                requireItem(method, path, item);
                source.append("    public ResponseEntity<").append(type).append("> update(@PathVariable(\"")
                        .append(parameter).append("\") long identifier, @Valid @RequestBody ")
                        .append(type).append("Request request) {\n")
                        .append("        if (!service.update(identifier, request)) throw new ").append(type)
                        .append("NotFoundException(identifier);\n")
                        .append("        return ResponseEntity.ok(service.findById(identifier));\n    }\n\n");
            }
            case "DELETE" -> {
                requireItem(method, path, item);
                source.append("    public ResponseEntity<Void> delete(@PathVariable(\"")
                        .append(parameter).append("\") long identifier) {\n")
                        .append("        if (!service.delete(identifier)) throw new ").append(type)
                        .append("NotFoundException(identifier);\n")
                        .append("        return ResponseEntity.noContent().build();\n    }\n\n");
            }
            default -> throw new IllegalStateException("Unreachable method mapping.");
        }
    }

    private void requireItem(String method, String path, boolean item) {
        if (!item) throw new IllegalArgumentException(method + " operation must target an item route: " + path);
    }

    private String pathVariable(String path) {
        int start = path.indexOf('{');
        int end = path.indexOf('}', start + 1);
        if (start < 0 || end <= start + 1 || path.indexOf('{', start + 1) >= 0) {
            throw new IllegalArgumentException("Controller item route must use one named path parameter: " + path);
        }
        return path.substring(start + 1, end);
    }

    private String javaString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
