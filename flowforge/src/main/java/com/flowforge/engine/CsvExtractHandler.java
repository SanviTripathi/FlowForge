package com.flowforge.engine;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.*;

public final class CsvExtractHandler implements TaskHandler {
    @Override public String taskType() { return "extract"; }

    @Override public void validateConfig(Map<String, Object> config) {
        TaskHandler.rejectUnsupportedFields(config, Set.of("endpoint"), taskType());
        Object source = config.get("endpoint");
        if (source != null && !(source instanceof String)) throw new IllegalArgumentException("Extract endpoint must be a string");
        if (source instanceof String value && !value.isBlank() && !value.equals("local://upload")) {
            throw new IllegalArgumentException("Unsupported extract source '" + value + "'; select a CSV at run time or use local://upload");
        }
        for (String key : List.of("handler", "command", "query")) if (config.containsKey(key)) {
            throw new IllegalArgumentException("Extract does not execute configured " + key + " values; select a CSV at run time");
        }
        if (config.containsKey("parameters")) throw new IllegalArgumentException("Extract does not support external source parameters; select a CSV at run time");
    }

    @Override public TaskOutput execute(TaskExecutionRequest request) throws Exception {
        if (!request.getDependencyOutputs().isEmpty()) {
            throw new IllegalStateException("Extract is an input task and cannot consume upstream records");
        }
        final TaskExecutionContext.RecordSink[] sinkRef = new TaskExecutionContext.RecordSink[1];
        List<String> parsedHeaders;
        try (Reader reader = request.getContext().openCsvInputReader()) {
            parsedHeaders = CsvData.streamParse(
                    reader,
                    true,
                    CsvData.DEFAULT_MAX_CELL_CHARS,
                    headers -> sinkRef[0] = request.getContext().openRecordSink(request.getTaskId(), headers),
                    row -> {
                        try {
                            sinkRef[0].write(row);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }
            );
            TaskExecutionContext.RecordSink sink = sinkRef[0];
            if (sink == null) {
                sink = request.getContext().openRecordSink(request.getTaskId(), parsedHeaders);
            }
            long count = sink.getRowCount();
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("inputRows", TaskOutput.countMetric(count));
            metrics.put("outputRows", TaskOutput.countMetric(count));
            return sink.finish(
                    List.of(),
                    metrics,
                    null,
                    "Read " + count + " records from " + request.getContext().getInputFileName()
            );
        } catch (UncheckedIOException e) {
            if (sinkRef[0] != null) try { sinkRef[0].close(); } catch (IOException ignored) { }
            throw e.getCause();
        } catch (Throwable t) {
            if (sinkRef[0] != null) try { sinkRef[0].close(); } catch (IOException ignored) { }
            throw t;
        }
    }
}
