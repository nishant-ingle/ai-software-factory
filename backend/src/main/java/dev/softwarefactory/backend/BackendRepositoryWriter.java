package dev.softwarefactory.backend;

import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ImplementationPlan.PlannedField;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Supplies a concrete JdbcTemplate repository with a stable CRUD interface to generated service code. */
@Component
public class BackendRepositoryWriter {
    public String create(PlannedEntity entity) {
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

        return "package generated.app." + packageName + ";\n\n"
                + "import java.sql.Statement;\nimport java.util.List;\nimport java.util.Optional;\n" + imports
                + "import org.springframework.jdbc.core.JdbcTemplate;\nimport org.springframework.jdbc.core.RowMapper;\n"
                + "import org.springframework.jdbc.support.GeneratedKeyHolder;\nimport org.springframework.jdbc.support.KeyHolder;\n"
                + "import org.springframework.stereotype.Repository;\n\n"
                + "@Repository\npublic class " + className + "Repository {\n"
                + "    private final JdbcTemplate jdbc;\n"
                + "    private final RowMapper<" + className + "> mapper = (rs, row) -> new " + className
                + "(rs.getObject(\"id\", Long.class), " + rowFields + ");\n\n"
                + "    public " + className + "Repository(JdbcTemplate jdbc) { this.jdbc = jdbc; }\n\n"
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
                + "    public boolean delete(long id) { return jdbc.update(\"DELETE FROM " + table + " WHERE id=?\", id) > 0; }\n"
                + "}\n";
    }
}
