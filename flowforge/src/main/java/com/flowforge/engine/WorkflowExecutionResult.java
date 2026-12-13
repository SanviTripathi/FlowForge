package com.flowforge.engine;

import com.flowforge.model.TaskStatus;

import java.util.*;

/**
 * Encapsulates the outcome of a workflow execution run.
 */
public class WorkflowExecutionResult {
    private final String workflowId;
    private final boolean successful;
    private final List<String> plannedOrder;
    private final List<String> executedTasks;
    private final Map<String, TaskStatus> taskStatuses;
    private final String failedTaskId;
    private final String failureReason;
    private final long durationMs;

    public WorkflowExecutionResult(
            String workflowId,
            boolean successful,
            List<String> plannedOrder,
            List<String> executedTasks,
            Map<String, TaskStatus> taskStatuses,
            String failedTaskId,
            String failureReason,
            long durationMs) {
        this.workflowId = workflowId;
        this.successful = successful;
        this.plannedOrder = plannedOrder != null ? Collections.unmodifiableList(plannedOrder) : Collections.emptyList();
        this.executedTasks = executedTasks != null ? Collections.unmodifiableList(executedTasks) : Collections.emptyList();
        this.taskStatuses = taskStatuses != null ? Collections.unmodifiableMap(new LinkedHashMap<>(taskStatuses)) : Collections.emptyMap();
        this.failedTaskId = failedTaskId;
        this.failureReason = failureReason;
        this.durationMs = durationMs;
    }

    public String getWorkflowId() {
        return workflowId;
    }

    public boolean isSuccessful() {
        return successful;
    }

    public List<String> getPlannedOrder() {
        return plannedOrder;
    }

    public List<String> getExecutedTasks() {
        return executedTasks;
    }

    public Map<String, TaskStatus> getTaskStatuses() {
        return taskStatuses;
    }

    public String getFailedTaskId() {
        return failedTaskId;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public long getDurationMs() {
        return durationMs;
    }

    @Override
    public String toString() {
        return "WorkflowExecutionResult{" +
                "workflowId='" + workflowId + '\'' +
                ", successful=" + successful +
                ", executed=" + executedTasks.size() + "/" + plannedOrder.size() +
                (failedTaskId != null ? ", failedTask='" + failedTaskId + '\'' : "") +
                (failureReason != null ? ", reason='" + failureReason + '\'' : "") +
                ", duration=" + durationMs + "ms" +
                '}';
    }
}
