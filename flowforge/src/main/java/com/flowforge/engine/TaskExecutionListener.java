package com.flowforge.engine;

import com.flowforge.model.Task;

/**
 * Listener interface for monitoring task lifecycle events during workflow execution.
 */
public interface TaskExecutionListener {
    /**
     * Triggered when a task begins execution.
     *
     * @param task the task that just started
     */
    default void onTaskStarted(Task task) {}

    /**
     * Triggered when a task finishes execution successfully.
     *
     * @param task the task that completed
     */
    default void onTaskCompleted(Task task) {}

    /**
     * Triggered when a task fails during execution.
     *
     * @param task         the task that failed
     * @param errorMessage reason for failure
     */
    default void onTaskFailed(Task task, String errorMessage) {}

    /**
     * Triggered when a task is skipped due to a failed or skipped prerequisite.
     *
     * @param task   the task that was skipped
     * @param reason reason the task was skipped
     */
    default void onTaskSkipped(Task task, String reason) {}
}
