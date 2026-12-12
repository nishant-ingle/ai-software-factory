package dev.softwarefactory.backend;

import java.util.List;

public record BackendGeneration(String schemaVersion, List<GeneratedFile> files) {
    public record GeneratedFile(String path, String contents) {}
}
