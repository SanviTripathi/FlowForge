package com.flowforge.engine;

import java.util.Map;
import java.util.Set;

/** Executes one supported task type using data from a single workflow run. */
public interface TaskHandler {
    String taskType();

    default void validateConfig(Map<String, Object> config) { }

    static void rejectUnsupportedFields(Map<String, Object> config, Set<String> supported, String type) {
        for (String field : config.keySet()) {
            if (!supported.contains(field)) {
                throw new IllegalArgumentException("Task type '" + type + "' does not support configuration field '" + field + "'");
            }
        }
    }

    TaskOutput execute(TaskExecutionRequest request) throws Exception;
}
