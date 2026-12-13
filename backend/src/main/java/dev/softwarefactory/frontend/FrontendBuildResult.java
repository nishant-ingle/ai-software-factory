package dev.softwarefactory.frontend;

public record FrontendBuildResult(boolean passed, int exitCode, long durationMillis,
        String command, String details, boolean timedOut) {}
