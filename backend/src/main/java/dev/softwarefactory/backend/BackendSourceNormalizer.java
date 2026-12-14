package dev.softwarefactory.backend;

import java.util.regex.Pattern;
import java.util.regex.Matcher;
import org.springframework.stereotype.Component;

/** Normalizes Jakarta validation imports in agent-produced Java before compilation. */
@Component
public class BackendSourceNormalizer {
    private static final Pattern VALIDATION_ANNOTATION = Pattern.compile("@Valid\\b");
    private static final Pattern PACKAGE_LINE = Pattern.compile("(?m)^package [^;]+;\\s*");
    private static final Pattern BOOLEAN_RETURN_OR_THROW = Pattern.compile(
            "(?m)^(\\h*)return\\s+(.+?)\\s*\\|\\|\\s*throw\\s+new\\s+([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*)\\((.*)\\);\\h*$");
    private static final Pattern RESPONSE_UPDATE_TERNARY = Pattern.compile(
            "(?m)^(\\h*)return\\s+ResponseEntity\\.ok\\(([\\w$]+\\.update\\(([^()]*)\\))\\s*\\?\\s*"
                    + "([\\w$]+\\.findById\\(([^()]*)\\))\\s*:\\s*ResponseEntity\\.notFound\\(\\)\\.build\\(\\)\\);\\h*$");

    public BackendGeneration.GeneratedFile normalize(BackendGeneration.GeneratedFile file) {
        if (file == null || file.contents() == null || !file.path().endsWith(".java")) return file;
        String source = file.contents().replace("javax.validation.", "jakarta.validation.");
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
}
