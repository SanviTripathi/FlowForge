package com.flowforge.engine;

import com.flowforge.model.Task;
import com.flowforge.model.TaskStatus;
import com.flowforge.model.Workflow;

import java.util.*;
import java.util.concurrent.*;

/**
 * Execution engine that runs workflow tasks in topologically sorted dependency order.
 * Tracks task states: PENDING, RUNNING, SUCCESS, and FAILED.
 */
public class WorkflowExecutionEngine {
    private final boolean stopOnFirstFailure;
    private final List<TaskExecutionListener> listeners;
    private final int parallelism;

    public WorkflowExecutionEngine() {
        this(true);
    }

    public WorkflowExecutionEngine(boolean stopOnFirstFailure) {
        this(stopOnFirstFailure, 1);
    }

    public WorkflowExecutionEngine(boolean stopOnFirstFailure, int parallelism) {
        if (parallelism < 1) throw new IllegalArgumentException("Parallelism must be at least one");
        this.stopOnFirstFailure = stopOnFirstFailure;
        this.parallelism = parallelism;
        this.listeners = new ArrayList<>();
    }

    /**
     * Registers a listener to receive task execution events.
     */
    public WorkflowExecutionEngine addListener(TaskExecutionListener listener) {
        if (listener != null) {
            this.listeners.add(listener);
        }
        return this;
    }

    /**
     * Executes the given workflow.
     *
     * @param workflow the workflow to execute
     * @return execution outcome containing status of each task
     */
    public WorkflowExecutionResult execute(Workflow workflow) {
        return execute(workflow, 0L);
    }

    /**
     * Executes the given workflow with an optional overall timeout in milliseconds (0 = no limit).
     *
     * @param workflow  the workflow to execute
     * @param timeoutMs overall execution timeout in milliseconds (<= 0 for unlimited)
     * @return execution outcome containing status of each task
     */
    public WorkflowExecutionResult execute(Workflow workflow, long timeoutMs) {
        if (workflow == null) {
            throw new IllegalArgumentException("Workflow cannot be null.");
        }

        // Validate workflow structure and cycle-freedom
        workflow.validate();

        // Reset all tasks to PENDING
        workflow.reset();

        List<String> plannedOrder = workflow.getExecutionOrder();
        if (parallelism > 1 && !stopOnFirstFailure) return executeParallel(workflow, plannedOrder, timeoutMs);
        List<String> executedTasks = new ArrayList<>();
        Map<String, TaskStatus> statuses = new LinkedHashMap<>();

        // Initialize status map
        for (String taskId : plannedOrder) {
            statuses.put(taskId, TaskStatus.PENDING);
        }

        long startTime = System.currentTimeMillis();
        boolean allSucceeded = true;
        String failedTaskId = null;
        String failureReason = null;
        boolean haltedEarly = false;

        for (String taskId : plannedOrder) {
            if (timeoutMs > 0 && (System.currentTimeMillis() - startTime) > timeoutMs) {
                allSucceeded = false;
                if (failedTaskId == null) {
                    failedTaskId = taskId;
                    failureReason = "Workflow execution timed out after " + timeoutMs + "ms.";
                }
                haltedEarly = true;
                break;
            }

            Task task = workflow.getTask(taskId);

            // Verify that all upstream prerequisites succeeded
            String failedPrerequisite = findUnsuccessfulDependency(workflow, taskId);
            if (failedPrerequisite != null) {
                // Cannot execute this task because a prerequisite did not succeed
                allSucceeded = false;
                String reason = "Skipped because upstream dependency '" + failedPrerequisite + "' did not succeed.";
                task.skip(reason);
                statuses.put(taskId, TaskStatus.SKIPPED);
                notifySkipped(task, reason);
                if (failedTaskId == null) {
                    failedTaskId = taskId;
                    failureReason = reason;
                }
                if (stopOnFirstFailure) {
                    haltedEarly = true;
                    break;
                }
                continue;
            }

            // Task begins execution
            notifyStarted(task);
            statuses.put(taskId, TaskStatus.RUNNING);

            boolean success = task.execute();
            statuses.put(taskId, task.getStatus());
            executedTasks.add(taskId);

            if (success) {
                notifyCompleted(task);
            } else {
                allSucceeded = false;
                if (failedTaskId == null) {
                    failedTaskId = taskId;
                    failureReason = task.getErrorMessage();
                }
                notifyFailed(task, task.getErrorMessage());

                if (stopOnFirstFailure) {
                    haltedEarly = true;
                    break;
                }
            }
        }

        // Propagate SKIPPED status to any downstream tasks blocked by a failed or skipped prerequisite
        if (haltedEarly) {
            for (String taskId : plannedOrder) {
                Task task = workflow.getTask(taskId);
                if (task.getStatus() == TaskStatus.PENDING) {
                    String failedPrerequisite = findUnsuccessfulOrSkippedDependency(workflow, taskId);
                    if (failedPrerequisite != null) {
                        String reason = "Skipped because upstream dependency '" + failedPrerequisite + "' did not succeed.";
                        task.skip(reason);
                        statuses.put(taskId, TaskStatus.SKIPPED);
                        notifySkipped(task, reason);
                    }
                }
            }
        }

        long durationMs = System.currentTimeMillis() - startTime;

        return new WorkflowExecutionResult(
                workflow.getId(),
                allSucceeded,
                plannedOrder,
                executedTasks,
                statuses,
                failedTaskId,
                failureReason,
                durationMs
        );
    }

    private String findUnsuccessfulDependency(Workflow workflow, String taskId) {
        for (String upstreamId : workflow.getDag().getDependencies(taskId)) {
            Task upstreamTask = workflow.getTask(upstreamId);
            if (upstreamTask == null || upstreamTask.getStatus() != TaskStatus.SUCCESS) {
                return upstreamId;
            }
        }
        return null;
    }

    private String findUnsuccessfulOrSkippedDependency(Workflow workflow, String taskId) {
        for (String upstreamId : workflow.getDag().getDependencies(taskId)) {
            Task upstreamTask = workflow.getTask(upstreamId);
            if (upstreamTask == null || upstreamTask.getStatus() == TaskStatus.FAILED || upstreamTask.getStatus() == TaskStatus.SKIPPED) {
                return upstreamId;
            }
        }
        return null;
    }

    private WorkflowExecutionResult executeParallel(Workflow workflow, List<String> plannedOrder, long timeoutMs) {
        long startTime = System.currentTimeMillis();
        ExecutorService executor = Executors.newFixedThreadPool(parallelism, runnable -> {
            Thread thread = new Thread(runnable, "flowforge-task");
            thread.setDaemon(true);
            return thread;
        });
        Map<String, CompletableFuture<Boolean>> futures = new LinkedHashMap<>();
        try {
            for (String taskId : plannedOrder) {
                Task task = workflow.getTask(taskId);
                List<String> dependencies = new ArrayList<>(workflow.getDag().getDependencies(taskId));
                CompletableFuture<?>[] prerequisiteFutures = dependencies.stream().map(futures::get).toArray(CompletableFuture[]::new);
                CompletableFuture<Boolean> future = CompletableFuture.allOf(prerequisiteFutures).thenApplyAsync(ignored -> {
                    for (String dependencyId : dependencies) {
                        Task upstream = workflow.getTask(dependencyId);
                        if (upstream == null || upstream.getStatus() != TaskStatus.SUCCESS) {
                            String reason = "Skipped because upstream dependency '" + dependencyId + "' did not succeed.";
                            task.skip(reason);
                            notifySkipped(task, reason);
                            return false;
                        }
                    }
                    if (timeoutMs > 0 && (System.currentTimeMillis() - startTime) > timeoutMs) {
                        String reason = "Skipped because workflow timeout (" + timeoutMs + "ms) elapsed.";
                        task.skip(reason);
                        notifySkipped(task, reason);
                        return false;
                    }
                    notifyStarted(task);
                    boolean success = task.execute();
                    if (success) notifyCompleted(task);
                    else notifyFailed(task, task.getErrorMessage());
                    return success;
                }, executor);
                futures.put(taskId, future);
            }
            CompletableFuture<Void> all = CompletableFuture.allOf(futures.values().toArray(CompletableFuture[]::new));
            if (timeoutMs > 0) {
                try {
                    all.get(timeoutMs, TimeUnit.MILLISECONDS);
                } catch (TimeoutException e) {
                    for (CompletableFuture<Boolean> f : futures.values()) f.cancel(true);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ignored) {
                }
            } else {
                all.join();
            }
        } finally {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        List<String> executed = new ArrayList<>();
        Map<String, TaskStatus> statuses = new LinkedHashMap<>();
        String failedTaskId = null, failureReason = null;
        boolean success = true;
        for (String taskId : plannedOrder) {
            Task task = workflow.getTask(taskId);
            TaskStatus status = task.getStatus();
            if (status == TaskStatus.RUNNING) {
                // Interrupted/timed-out before clean completion
                task.setStatus(TaskStatus.FAILED);
                task.setErrorMessage("Task aborted due to workflow timeout or cancellation");
                status = TaskStatus.FAILED;
            }
            statuses.put(taskId, status);
            if (status == TaskStatus.SUCCESS || status == TaskStatus.FAILED) executed.add(taskId);
            if (status == TaskStatus.FAILED) {
                success = false;
                if (failedTaskId == null) {
                    failedTaskId = taskId;
                    failureReason = task.getErrorMessage();
                }
            } else if (status == TaskStatus.SKIPPED || status == TaskStatus.PENDING) {
                success = false;
            }
        }
        if (success && executed.size() != plannedOrder.size()) {
            success = false;
            failedTaskId = plannedOrder.stream().filter(id -> workflow.getTask(id).getStatus() != TaskStatus.SUCCESS).findFirst().orElse(null);
            failureReason = "Prerequisite dependencies did not succeed.";
        }
        return new WorkflowExecutionResult(workflow.getId(), success, plannedOrder, executed, statuses, failedTaskId, failureReason, System.currentTimeMillis() - startTime);
    }

    private void notifyStarted(Task task) {
        for (TaskExecutionListener listener : listeners) {
            try {
                listener.onTaskStarted(task);
            } catch (Exception ignored) {
                // Listener exceptions should not disrupt engine execution
            }
        }
    }

    private void notifyCompleted(Task task) {
        for (TaskExecutionListener listener : listeners) {
            try {
                listener.onTaskCompleted(task);
            } catch (Exception ignored) {
                // Listener exceptions should not disrupt engine execution
            }
        }
    }

    private void notifyFailed(Task task, String errorMessage) {
        for (TaskExecutionListener listener : listeners) {
            try {
                listener.onTaskFailed(task, errorMessage);
            } catch (Exception ignored) {
                // Listener exceptions should not disrupt engine execution
            }
        }
    }

    private void notifySkipped(Task task, String reason) {
        for (TaskExecutionListener listener : listeners) {
            try {
                listener.onTaskSkipped(task, reason);
            } catch (Exception ignored) {
                // Listener exceptions should not disrupt engine execution
            }
        }
    }

    public boolean isStopOnFirstFailure() {
        return stopOnFirstFailure;
    }
}
