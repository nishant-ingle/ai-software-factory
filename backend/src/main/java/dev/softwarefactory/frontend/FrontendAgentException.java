package dev.softwarefactory.frontend;

public class FrontendAgentException extends RuntimeException {
    private final boolean retryable;

    public FrontendAgentException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public FrontendAgentException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
