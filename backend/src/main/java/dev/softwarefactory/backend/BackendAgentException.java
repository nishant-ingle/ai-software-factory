package dev.softwarefactory.backend;

public class BackendAgentException extends RuntimeException {
    private final boolean retryable;

    public BackendAgentException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public BackendAgentException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
