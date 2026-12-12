package dev.softwarefactory.backend;

public record BackendBuildResult(boolean passed, int exitCode, long durationMillis,
        String command, String details, boolean timedOut) {}
