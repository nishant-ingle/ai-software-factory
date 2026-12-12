package dev.softwarefactory.runs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="factory.temporal.enabled", havingValue="true", matchIfMissing=true)
public class RunRecoveryListener {
    private final RunService runs;
    public RunRecoveryListener(RunService runs) { this.runs=runs; }
    @EventListener(ApplicationReadyEvent.class)
    public void resumeQueued() { runs.reconcileConfirmedSubmissions(); }
}

