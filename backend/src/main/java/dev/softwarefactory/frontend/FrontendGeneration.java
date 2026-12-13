package dev.softwarefactory.frontend;

import java.util.List;

public record FrontendGeneration(String schemaVersion, List<GeneratedFile> files) {
    public record GeneratedFile(String path, String contents) {}
}
