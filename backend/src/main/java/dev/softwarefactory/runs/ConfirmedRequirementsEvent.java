package dev.softwarefactory.runs;

import java.util.UUID;

public record ConfirmedRequirementsEvent(UUID sessionId, int version) {}
