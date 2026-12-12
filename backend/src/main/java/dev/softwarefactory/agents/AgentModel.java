package dev.softwarefactory.agents;

/** Small model boundary shared by planner and test-authoring activities. */
public interface AgentModel {
    String complete(String systemPrompt, String userPrompt);
}
