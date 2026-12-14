package dev.softwarefactory.backend;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Stable Java, package, SQL, and OpenAPI names for a validated plan value. */
public final class BackendNames {
    private static final Set<String> JAVA_KEYWORDS = Set.of("abstract", "assert", "boolean", "break", "byte", "case", "catch",
            "char", "class", "const", "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally",
            "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native", "new",
            "package", "private", "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized",
            "this", "throw", "throws", "transient", "try", "void", "volatile", "while", "record", "sealed", "permits", "var");
    private static final Set<String> SQL_RESERVED_COLUMNS = Set.of("year", "user", "value", "values", "order", "group", "select",
            "from", "where", "table", "column", "index", "key", "primary", "foreign", "references", "check", "constraint",
            "limit", "offset", "timestamp", "date", "time", "interval", "schema", "rank", "start", "end", "level", "path");

    private BackendNames() {}

    public static String className(String value) {
        StringBuilder result = new StringBuilder();
        for (String token : tokens(value)) result.append(Character.toUpperCase(token.charAt(0))).append(token.substring(1));
        requireName(value, result);
        return result.toString();
    }

    public static String fieldName(String value) {
        String result = className(value);
        result = Character.toLowerCase(result.charAt(0)) + result.substring(1);
        if (JAVA_KEYWORDS.contains(result)) result += "Value";
        return result;
    }

    public static String packageName(String value) {
        return Arrays.stream(tokens(value)).map(token -> token.toLowerCase(Locale.ROOT)).collect(Collectors.joining(""));
    }

    public static String columnName(String value) {
        String column = Arrays.stream(tokens(value)).map(token -> token.toLowerCase(Locale.ROOT)).collect(Collectors.joining("_"));
        return SQL_RESERVED_COLUMNS.contains(column) ? column + "_value" : column;
    }

    public static String tableName(String entityName) {
        return "app_" + columnName(entityName);
    }

    public static String javaType(String type) {
        return switch (normalizeType(type)) {
            case "string" -> "String";
            case "integer" -> "Integer";
            case "long" -> "Long";
            case "number" -> "BigDecimal";
            case "boolean" -> "Boolean";
            case "date" -> "LocalDate";
            case "datetime" -> "LocalDateTime";
            case "uuid" -> "UUID";
            default -> throw new IllegalArgumentException("Unsupported CRUD field type.");
        };
    }

    public static String sqlType(String type) {
        return switch (normalizeType(type)) {
            case "string" -> "VARCHAR(255)";
            case "integer" -> "INTEGER";
            case "long" -> "BIGINT";
            case "number" -> "DECIMAL(19, 4)";
            case "boolean" -> "BOOLEAN";
            case "date" -> "DATE";
            case "datetime" -> "TIMESTAMP";
            case "uuid" -> "UUID";
            default -> throw new IllegalArgumentException("Unsupported CRUD field type.");
        };
    }

    public static String openApiType(String type) {
        return switch (normalizeType(type)) {
            case "string", "date", "datetime", "uuid" -> "string";
            case "integer", "long" -> "integer";
            case "number" -> "number";
            case "boolean" -> "boolean";
            default -> throw new IllegalArgumentException("Unsupported CRUD field type.");
        };
    }

    public static String openApiFormat(String type) {
        return switch (normalizeType(type)) {
            case "date" -> "date";
            case "datetime" -> "date-time";
            case "uuid" -> "uuid";
            case "long" -> "int64";
            case "number" -> "decimal";
            default -> "";
        };
    }

    public static String normalizeType(String type) {
        if (type == null) throw new IllegalArgumentException("CRUD field type is required.");
        return switch (type.trim().toLowerCase(Locale.ROOT)) {
            case "string", "text", "email", "url" -> "string";
            case "int", "integer", "count", "counter", "quantity" -> "integer";
            case "long" -> "long";
            case "number", "decimal", "float", "double" -> "number";
            case "bool", "boolean" -> "boolean";
            case "date" -> "date";
            case "datetime", "date-time", "timestamp" -> "datetime";
            case "uuid" -> "uuid";
            default -> throw new IllegalArgumentException("Unsupported CRUD field type '" + type + "'.");
        };
    }

    private static String[] tokens(String value) {
        if (value == null) throw new IllegalArgumentException("Names in the plan must not be null.");
        String separated = value.replaceAll("([a-z0-9])([A-Z])", "$1 $2");
        String[] result = separated.split("[^A-Za-z0-9]+");
        result = Arrays.stream(result).filter(token -> !token.isBlank()).toArray(String[]::new);
        if (result.length == 0) throw new IllegalArgumentException("Plan name cannot be converted to a Java or SQL identifier.");
        return result;
    }

    private static void requireName(String original, StringBuilder normalized) {
        if (normalized.isEmpty() || !Character.isJavaIdentifierStart(normalized.charAt(0))) {
            throw new IllegalArgumentException("Plan name '" + original + "' cannot be converted to a Java identifier.");
        }
        for (int index = 1; index < normalized.length(); index++) {
            if (!Character.isJavaIdentifierPart(normalized.charAt(index))) {
                throw new IllegalArgumentException("Plan name '" + original + "' cannot be converted to a Java identifier.");
            }
        }
    }
}
