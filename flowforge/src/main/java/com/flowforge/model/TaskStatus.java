package com.flowforge.model;

/**
 * Represents the execution state of a task in FlowForge.
 */
public enum TaskStatus {
    /**
     * The task is waiting to be executed or waiting for upstream dependencies to finish.
     */
    PENDING,

    /**
     * The task is currently running.
     */
    RUNNING,

    /**
     * The task finished execution successfully.
     */
    SUCCESS,

    /**
     * The task encountered an error or exception during execution.
     */
    FAILED,

    /**
     * The task was skipped because an upstream dependency failed or was skipped.
     */
    SKIPPED;

    /**
     * Checks if this status is terminal (cannot transition further).
     *
     * @return true if the status is SUCCESS, FAILED, or SKIPPED.
     */
    public boolean isTerminal() {
        return this == SUCCESS || this == FAILED || this == SKIPPED;
    }
}
