package dev.softwarefactory.runs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name="factory.temporal.enabled", havingValue="false")
public class TemporalDisabledConfiguration {
    @Bean GenerationWorkflowStarter disabledTemporalStarter() {
        return (workflowId, input) -> { throw new IllegalStateException("Temporal orchestration is disabled."); };
    }
}

