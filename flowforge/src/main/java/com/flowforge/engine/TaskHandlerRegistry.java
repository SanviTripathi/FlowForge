package com.flowforge.engine;

import java.nio.file.Path;
import java.util.*;

/** Registry of concrete task handlers supported by this FlowForge runtime. */
public final class TaskHandlerRegistry {
    private final Map<String, TaskHandler> handlers;

    public TaskHandlerRegistry(Collection<? extends TaskHandler> handlers) {
        Map<String, TaskHandler> registered = new LinkedHashMap<>();
        for (TaskHandler handler : handlers) {
            String type = Objects.requireNonNull(handler.taskType(), "task type").trim();
            if (type.isEmpty()) throw new IllegalArgumentException("Task handler type cannot be blank");
            if (registered.putIfAbsent(type, handler) != null) throw new IllegalArgumentException("Duplicate task handler type: " + type);
        }
        this.handlers = Collections.unmodifiableMap(registered);
    }

    public static TaskHandlerRegistry csvHandlers(Path dataDirectory) {
        return new TaskHandlerRegistry(List.of(
                new CsvExtractHandler(), new XlsxExtractHandler(), new CsvValidateHandler(), new CsvTransformHandler(),
                new CsvLoadHandler(dataDirectory), new HttpRequestHandler(), new FailTaskHandler()));
    }

    public TaskHandler require(String taskType) {
        TaskHandler handler = handlers.get(taskType);
        if (handler == null) throw new IllegalArgumentException("Unsupported task type: " + taskType);
        return handler;
    }

    public boolean supports(String taskType) { return handlers.containsKey(taskType); }
    public Set<String> supportedTypes() { return handlers.keySet(); }

    public void validateConfig(String taskType, Map<String, Object> config) {
        TaskHandler handler = handlers.get(taskType);
        if (handler != null) handler.validateConfig(config);
    }
}
