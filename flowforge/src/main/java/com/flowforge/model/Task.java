package com.flowforge.model;

import java.util.Objects;

/**
 * Represents an individual executable unit of work within a workflow.
 */
public class Task {
    private final String id;
    private final String name;
    private String description;
    private volatile Runnable action;
    private volatile TaskStatus status;
    private volatile String errorMessage;
    private volatile long executionTimeMs;

    /**
     * Creates a task without a handler. Execution fails until an action is installed.
     *
     * @param id   unique identifier of the task (must not be null or blank)
     * @param name human-readable name of the task
     */
    public Task(String id, String name) {
        this(id, name, "", null);
    }

    /**
     * Creates a task with an executable action.
     *
     * @param id     unique identifier of the task (must not be null or blank)
     * @param name   human-readable name of the task
     * @param action executable logic to run
     */
    public Task(String id, String name, Runnable action) {
        this(id, name, "", action);
    }

    /**
     * Creates a task with description and an executable action.
     *
     * @param id          unique identifier of the task (must not be null or blank)
     * @param name        human-readable name of the task
     * @param description optional description of the task
     * @param action      executable logic to run
     */
    public Task(String id, String name, String description, Runnable action) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Task id cannot be null or blank.");
        }
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Task name cannot be null or blank.");
        }
        this.id = id.trim();
        this.name = name.trim();
        this.description = description == null ? "" : description.trim();
        this.action = action == null ? () -> { throw new IllegalStateException("No executable task handler is configured"); } : action;
        this.status = TaskStatus.PENDING;
        this.errorMessage = null;
        this.executionTimeMs = 0;
    }

    /**
     * Executes the task action, safely capturing status transitions and errors.
     *
     * @return true if the task executed successfully; false if it failed.
     */
    public boolean execute() {
        this.status = TaskStatus.RUNNING;
        this.errorMessage = null;
        long start = System.currentTimeMillis();

        try {
            this.action.run();
            this.status = TaskStatus.SUCCESS;
            return true;
        } catch (RuntimeException t) {
            this.status = TaskStatus.FAILED;
            this.errorMessage = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            return false;
        } finally {
            this.executionTimeMs = System.currentTimeMillis() - start;
        }
    }

    /**
     * Marks this task as SKIPPED because a prerequisite dependency failed or was skipped.
     *
     * @param reason human-readable explanation for skipping this task
     */
    public void skip(String reason) {
        this.status = TaskStatus.SKIPPED;
        this.errorMessage = reason != null ? reason : "Skipped due to failed upstream dependency";
        this.executionTimeMs = 0;
    }

    /**
     * Resets the task state back to PENDING.
     */
    public void reset() {
        this.status = TaskStatus.PENDING;
        this.errorMessage = null;
        this.executionTimeMs = 0;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description.trim();
    }

    public Runnable getAction() {
        return action;
    }

    public void setAction(Runnable action) {
        this.action = action == null ? () -> { throw new IllegalStateException("No executable task handler is configured"); } : action;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(TaskStatus status) {
        this.status = status != null ? status : TaskStatus.PENDING;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public long getExecutionTimeMs() {
        return executionTimeMs;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Task)) return false;
        Task task = (Task) o;
        return Objects.equals(id, task.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "Task{" +
                "id='" + id + '\'' +
                ", name='" + name + '\'' +
                ", status=" + status +
                (errorMessage != null ? ", error='" + errorMessage + '\'' : "") +
                ", time=" + executionTimeMs + "ms" +
                '}';
    }
}
