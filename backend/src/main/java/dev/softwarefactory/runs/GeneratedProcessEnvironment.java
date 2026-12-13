package dev.softwarefactory.runs;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Pattern;

/** Prevents generated project commands from inheriting factory credentials. */
public final class GeneratedProcessEnvironment {
    private static final Pattern SENSITIVE_NAME = Pattern.compile("(?i)(API[_-]?KEY|ACCESS[_-]?KEY|SECRET|TOKEN|PASSWORD|CREDENTIAL|AUTH|COOKIE)");

    private GeneratedProcessEnvironment() {}

    public static ProcessBuilder removeSecrets(ProcessBuilder process) {
        var environment = process.environment();
        var sensitive = new ArrayList<String>();
        for (String name : environment.keySet()) {
            if (SENSITIVE_NAME.matcher(name.toUpperCase(Locale.ROOT)).find()) sensitive.add(name);
        }
        sensitive.forEach(environment::remove);
        return process;
    }
}
