package com.flowforge.engine;

import java.util.Map;
import java.util.Set;

/** Deterministic failure task retained for workflow failure-path verification. */
public final class FailTaskHandler implements TaskHandler {
    @Override public String taskType() { return "fail"; }
    @Override public void validateConfig(Map<String, Object> config) { TaskHandler.rejectUnsupportedFields(config, Set.of("message"), taskType()); }
    @Override public TaskOutput execute(TaskExecutionRequest request) {
        throw new IllegalStateException(String.valueOf(request.getConfig().getOrDefault("message", "Configured task failure")));
    }
}
