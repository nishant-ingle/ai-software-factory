package dev.softwarefactory.testing;

public class TestAuthoringException extends RuntimeException {
    private final boolean retryable;

    public TestAuthoringException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public TestAuthoringException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
