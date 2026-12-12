package dev.softwarefactory.planning;

public class PlanningException extends RuntimeException {
    private final boolean retryable;

    public PlanningException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public PlanningException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
