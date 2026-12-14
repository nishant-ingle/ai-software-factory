package dev.softwarefactory.backend;

import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Supplies a concrete JdbcTemplate repository with a stable CRUD interface to generated service code. */
@Component
public class BackendRepositoryWriter {
    public String create(PlannedEntity entity) {
        return create(entity, List.of());
    }

    public String create(PlannedEntity entity, List<String> supportedFigureNames) {
        return create(entity, supportedFigureNames, List.of());
    }

    public String create(PlannedEntity entity, List<String> supportedFigureNames, List<Map<String, String>> preloadedRows) {
        String className = BackendNames.className(entity.name());
        String packageName = BackendNames.packageName(entity.name());
        String table = BackendNames.tableName(entity.name());
        List<PlannedField> fields = entity.fields();
        if (fields == null || fields.isEmpty()) throw new IllegalArgumentException("A CRUD entity must have at least one field.");

        String imports = fields.stream().map(field -> BackendNames.javaType(field.type())).distinct()
                .filter(type -> List.of("BigDecimal", "LocalDate", "LocalDateTime", "UUID").contains(type))
                .map(type -> "import " + switch (type) {
                    case "BigDecimal" -> "java.math.BigDecimal";
                    case "LocalDate" -> "java.time.LocalDate";
                    case "LocalDateTime" -> "java.time.LocalDateTime";
                    case "UUID" -> "java.util.UUID";
                    default -> throw new IllegalStateException();
                } + ";\n")
                .collect(Collectors.joining());
        String columns = fields.stream().map(field -> BackendNames.columnName(field.name())).collect(Collectors.joining(","));
        String insertMarkers = fields.stream().map(ignored -> "?").collect(Collectors.joining(","));
        String assignments = fields.stream().map(field -> BackendNames.columnName(field.name()) + "=?").collect(Collectors.joining(","));
        String rowFields = fields.stream().map(field -> "rs.getObject(\"" + BackendNames.columnName(field.name()) + "\", "
                + BackendNames.javaType(field.type()) + ".class)").collect(Collectors.joining(", "));
        String setterLines = fields.stream().map((field) -> "            statement.setObject(" + (fields.indexOf(field) + 1)
                + ", request." + BackendNames.fieldName(field.name()) + "());\n").collect(Collectors.joining());
        String updateArguments = fields.stream().map(field -> "request." + BackendNames.fieldName(field.name()) + "()")
                .collect(Collectors.joining(", "));
        String updateCall = updateArguments + ", id";
        List<String> seededNames = supportedFigureNames == null ? List.of() : supportedFigureNames.stream()
                .filter(name -> name != null && !name.isBlank()).distinct().toList();
        List<Map<String, String>> catalogRows = preloadedRows == null ? List.of() : List.copyOf(preloadedRows);
        String figurePreloadMethod = seededNames.isEmpty() ? "" : "preload"
                + (className.endsWith("s") ? className : className + "s");
        String catalogPreloadMethod = catalogRows.isEmpty() ? "" : "preload" + className + "Catalog";
        String preloadCalls = java.util.stream.Stream.of(figurePreloadMethod, catalogPreloadMethod)
                .filter(method -> !method.isEmpty()).map(method -> " this." + method + "();")
                .collect(Collectors.joining());

        StringBuilder source = new StringBuilder("package generated.app." + packageName + ";\n\n"
                + "import java.sql.Statement;\nimport java.util.List;\nimport java.util.Optional;\n" + imports
                + "import org.springframework.jdbc.core.JdbcTemplate;\nimport org.springframework.jdbc.core.RowMapper;\n"
                + "import org.springframework.jdbc.support.GeneratedKeyHolder;\nimport org.springframework.jdbc.support.KeyHolder;\n"
                + "import org.springframework.stereotype.Repository;\n\n"
                + "@Repository\npublic class " + className + "Repository {\n"
                + "    private final JdbcTemplate jdbc;\n"
                + "    private final RowMapper<" + className + "> mapper = (rs, row) -> new " + className
                + "(rs.getObject(\"id\", Long.class), " + rowFields + ");\n\n"
                + "    public " + className + "Repository(JdbcTemplate jdbc) { this.jdbc = jdbc;" + preloadCalls + " }\n\n"
                + "    public List<" + className + "> findAll() { return jdbc.query(\"SELECT id," + columns + " FROM " + table
                + " ORDER BY id\", mapper); }\n"
                + "    public Optional<" + className + "> findById(long id) { return jdbc.query(\"SELECT id," + columns + " FROM " + table
                + " WHERE id=?\", mapper, id).stream().findFirst(); }\n"
                + "    public " + className + " create(" + className + "Request request) {\n"
                + "        KeyHolder key = new GeneratedKeyHolder();\n"
                + "        jdbc.update(connection -> {\n"
                + "            var statement = connection.prepareStatement(\"INSERT INTO " + table + "(" + columns + ") VALUES ("
                + insertMarkers + ")\", Statement.RETURN_GENERATED_KEYS);\n"
                + setterLines
                + "            return statement;\n        }, key);\n"
                + "        Number id = key.getKey();\n"
                + "        return findById(id.longValue()).orElseThrow(() -> new IllegalStateException(\"Inserted " + className + " was not found.\"));\n"
                + "    }\n"
                + "    public boolean update(long id, " + className + "Request request) {\n"
                + "        return jdbc.update(\"UPDATE " + table + " SET " + assignments + " WHERE id=?\", " + updateCall + ") > 0;\n"
                + "    }\n"
                + "    public boolean delete(long id) { return jdbc.update(\"DELETE FROM " + table + " WHERE id=?\", id) > 0; }\n");
        if (!seededNames.isEmpty()) {
            PlannedField nameField = fields.stream().filter(field -> field.name().equalsIgnoreCase("name")
                    || field.name().toLowerCase(java.util.Locale.ROOT).endsWith("name")).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("A supported figure needs a name field."));
            String column = BackendNames.columnName(nameField.name());
            source.append("\n    private void ").append(figurePreloadMethod).append("() {\n");
            for (String name : seededNames) {
                source.append("        jdbc.update(\"INSERT INTO ").append(table).append('(').append(column)
                        .append(") SELECT ? WHERE NOT EXISTS (SELECT 1 FROM ").append(table).append(" WHERE ")
                        .append(column).append(" = ?)\", \"").append(javaString(name)).append("\", \"")
                        .append(javaString(name)).append("\");\n");
            }
            source.append("    }\n");
        }
        if (!catalogRows.isEmpty()) appendCatalogPreload(source, entity, table, catalogRows);
        return source.append("}\n").toString();
    }

    private void appendCatalogPreload(StringBuilder source, PlannedEntity entity, String table,
            List<Map<String, String>> catalogRows) {
        PlannedField nameField = entity.fields().stream().filter(field -> {
            String name = field.name().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
            return name.equals("name") || name.equals("breed") || name.endsWith("breedname");
        }).findFirst().orElseThrow(() -> new IllegalArgumentException("A preloaded catalog needs a name field."));
        List<String> columns = entity.fields().stream().map(field -> BackendNames.columnName(field.name())).toList();
        String columnList = String.join(",", columns);
        String placeholders = entity.fields().stream().map(ignored -> "?").collect(Collectors.joining(","));
        String nameColumn = BackendNames.columnName(nameField.name());
        source.append("\n    private void preload").append(BackendNames.className(entity.name())).append("Catalog() {\n");
        for (Map<String, String> row : catalogRows) {
            List<String> values = entity.fields().stream().map(field -> row.get(field.name())).toList();
            if (values.stream().anyMatch(value -> value == null || value.isBlank())) {
                throw new IllegalArgumentException("Every required catalog field needs a nonblank seed value.");
            }
            source.append("        jdbc.update(\"INSERT INTO ").append(table).append('(').append(columnList)
                    .append(") SELECT ").append(placeholders).append(" WHERE NOT EXISTS (SELECT 1 FROM ")
                    .append(table).append(" WHERE ").append(nameColumn).append(" = ?)\", ")
                    .append(values.stream().map(value -> "\"" + javaString(value) + "\"")
                            .collect(Collectors.joining(", ")))
                    .append(", \"").append(javaString(row.get(nameField.name()))).append("\");\n");
        }
        source.append("    }\n");
    }

    private String javaString(String value) { return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r"); }
}
