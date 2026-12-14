package dev.softwarefactory.backend;

import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Normalizes Jakarta validation imports in agent-produced Java before compilation. */
@Component
public class BackendSourceNormalizer {
    private static final Pattern VALIDATION_ANNOTATION = Pattern.compile("@Valid\\b");
    private static final Pattern PACKAGE_LINE = Pattern.compile("(?m)^package [^;]+;\\s*");

    public BackendGeneration.GeneratedFile normalize(BackendGeneration.GeneratedFile file) {
        if (file == null || file.contents() == null || !file.path().endsWith(".java")) return file;
        String source = file.contents().replace("javax.validation.", "jakarta.validation.");
        if (VALIDATION_ANNOTATION.matcher(source).find()
                && !source.contains("import jakarta.validation.Valid;")
                && !source.contains("jakarta.validation.Valid")) {
            var matcher = PACKAGE_LINE.matcher(source);
            if (matcher.find()) source = matcher.replaceFirst(matcher.group() + "\nimport jakarta.validation.Valid;\n");
        }
        return new BackendGeneration.GeneratedFile(file.path(), source);
    }
}
