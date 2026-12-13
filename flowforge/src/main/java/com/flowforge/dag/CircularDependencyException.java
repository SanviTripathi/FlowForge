package com.flowforge.dag;

import java.util.Collections;
import java.util.List;

/**
 * Thrown when a cycle is detected within task dependencies.
 */
public class CircularDependencyException extends RuntimeException {
    private final List<String> cyclePath;

    public CircularDependencyException(List<String> cyclePath) {
        super(formatMessage(cyclePath));
        this.cyclePath = cyclePath != null ? Collections.unmodifiableList(cyclePath) : Collections.emptyList();
    }

    public CircularDependencyException(String message) {
        super(message);
        this.cyclePath = Collections.emptyList();
    }

    public List<String> getCyclePath() {
        return cyclePath;
    }

    private static String formatMessage(List<String> cyclePath) {
        if (cyclePath == null || cyclePath.isEmpty()) {
            return "Circular dependency detected in workflow.";
        }
        return "Circular dependency detected: " + String.join(" -> ", cyclePath);
    }
}
