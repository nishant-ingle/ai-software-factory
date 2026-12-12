package dev.softwarefactory.runs;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ConfirmedRequirementsListener {
    private final RunService runs;
    public ConfirmedRequirementsListener(RunService runs) { this.runs=runs; }
    @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
    public void startRun(ConfirmedRequirementsEvent event) { runs.submit(event.sessionId(), event.version()); }
}
