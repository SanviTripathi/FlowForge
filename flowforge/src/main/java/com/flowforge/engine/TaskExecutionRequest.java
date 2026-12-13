package com.flowforge.engine;

import java.io.IOException;
import java.util.*;

/** Immutable task invocation details and outputs of its declared prerequisites. */
public final class TaskExecutionRequest {
    private static final int MAX_REJECTED_SAMPLE = 500;
    private final String taskId;
    private final Map<String, Object> config;
    private final Map<String, TaskOutput> dependencyOutputs;
    private final TaskExecutionContext context;

    TaskExecutionRequest(String taskId, Map<String, Object> config, Map<String, TaskOutput> dependencyOutputs,
                         TaskExecutionContext context) {
        this.taskId = taskId;
        this.config = Collections.unmodifiableMap(new LinkedHashMap<>(config));
        this.dependencyOutputs = Collections.unmodifiableMap(new LinkedHashMap<>(dependencyOutputs));
        this.context = context;
    }

    public String getTaskId() { return taskId; }
    public Map<String, Object> getConfig() { return config; }
    public Map<String, TaskOutput> getDependencyOutputs() { return dependencyOutputs; }
    public TaskExecutionContext getContext() { return context; }

    /**
     * Resolves upstream data for a data handler.
     * If one direct dependency exists, returns it directly.
     * If multiple upstream branches join into this task, deterministically unions their headers and records.
     */
    public TaskOutput requireSingleDependencyOutput() throws IOException {
        if (dependencyOutputs.isEmpty()) {
            throw new IllegalStateException("Task '" + taskId + "' requires at least one upstream data output; found 0");
        }
        if (dependencyOutputs.size() == 1) {
            return dependencyOutputs.values().iterator().next();
        }

        // Deterministic branch order by dependency task ID
        List<String> orderedIds = new ArrayList<>(dependencyOutputs.keySet());
        Collections.sort(orderedIds);

        List<String> mergedHeaders = new ArrayList<>();
        Set<String> seenHeaders = new LinkedHashSet<>();
        List<Map<String, Object>> mergedRejected = new ArrayList<>();
        Map<String, Object> mergedMetrics = new LinkedHashMap<>();

        for (String depId : orderedIds) {
            TaskOutput out = dependencyOutputs.get(depId);
            for (String h : out.getHeaders()) {
                if (seenHeaders.add(h)) mergedHeaders.add(h);
            }
            if (mergedRejected.size() < MAX_REJECTED_SAMPLE) {
                for (Map<String, Object> rej : out.getRejectedRows()) {
                    if (mergedRejected.size() >= MAX_REJECTED_SAMPLE) break;
                    mergedRejected.add(rej);
                }
            }
            mergedMetrics.putAll(out.getMetrics());
        }

        if (mergedHeaders.isEmpty()) {
            throw new IllegalStateException("Joined upstream branches produced no column headers for task '" + taskId + "'");
        }

        try (TaskExecutionContext.RecordSink sink = context.openRecordSink(taskId + "-join", mergedHeaders)) {
            for (String depId : orderedIds) {
                TaskOutput out = dependencyOutputs.get(depId);
                out.streamRecords(row -> {
                    try {
                        Map<String, String> normalized = new LinkedHashMap<>(mergedHeaders.size() * 2);
                        for (String header : mergedHeaders) {
                            normalized.put(header, Objects.toString(row.get(header), ""));
                        }
                        sink.write(normalized);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                });
            }
            mergedMetrics.put("joinedBranches", orderedIds.size());
            mergedMetrics.put("outputRows", TaskOutput.countMetric(sink.getRowCount()));
            return sink.finish(mergedRejected, mergedMetrics, null, "Merged " + orderedIds.size() + " upstream branches");
        } catch (java.io.UncheckedIOException e) {
            throw e.getCause();
        }
    }
}
