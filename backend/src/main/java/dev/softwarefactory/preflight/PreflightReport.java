package dev.softwarefactory.preflight;

import java.util.List;

public record PreflightReport(
        String schemaVersion,
        String runId,
        int snapshotVersion,
        String capabilityCatalogVersion,
        Decision decision,
        String summary,
        List<String> blockers,
        List<Finding> findings,
        List<EnvironmentCheck> environmentChecks,
        String assessedAt) {

    public enum Decision { READY, NOT_DELIVERABLE }
    public enum FindingStatus { SUPPORTED, UNSUPPORTED, UNVERIFIED }

    public record Finding(String requirementId, String requirement, FindingStatus status,
            String capabilityId, String explanation, List<String> evidence) {}
    public record EnvironmentCheck(String name, String status, String summary) {}

    public PreflightReport {
        blockers = blockers == null ? List.of() : List.copyOf(blockers);
        findings = findings == null ? List.of() : List.copyOf(findings);
        environmentChecks = environmentChecks == null ? List.of() : List.copyOf(environmentChecks);
    }
}
