package dev.softwarefactory.testing;

import java.util.List;

/** Durable, reviewable record of tests authored from one validated E2B plan. */
public record TestAuthoringManifest(
        String schemaVersion,
        String planSchemaVersion,
        List<CriterionDisposition> criteria,
        List<AuthoredTest> tests) {

    public record CriterionDisposition(String criterionId, String disposition, String reason) {}

    public record AuthoredTest(
            String path,
            String kind,
            List<String> criterionIds,
            List<String> pageNames,
            List<ApiCheck> apiChecks,
            String expectedInitialStatus,
            String contents) {}

    public record ApiCheck(String method, String path) {}

    public record Artifact(String path, String kind, List<String> criterionIds,
            String expectedInitialStatus, String sha256) {}

    public record Persisted(String schemaVersion, String planSchemaVersion,
            List<CriterionDisposition> criteria, List<Artifact> tests,
            int automatedCriteria, int manualCriteria) {}
}
