package dev.softwarefactory.backend;

import java.nio.file.Path;

public interface BackendBuildRunner {
    BackendBuildResult run(Path workspace);
}
