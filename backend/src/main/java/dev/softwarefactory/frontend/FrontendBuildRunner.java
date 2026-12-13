package dev.softwarefactory.frontend;

import java.nio.file.Path;

public interface FrontendBuildRunner {
    FrontendBuildResult run(Path workspace);
}
