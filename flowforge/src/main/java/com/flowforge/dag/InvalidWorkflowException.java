package com.flowforge.dag;

/**
 * Thrown when a workflow structure or dependency is invalid.
 */
public class InvalidWorkflowException extends RuntimeException {
    public InvalidWorkflowException(String message) {
        super(message);
    }

    public InvalidWorkflowException(String message, Throwable cause) {
        super(message, cause);
    }
}
