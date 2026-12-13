package com.flowforge.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/** Immutable or stream-backed result published by a task for its dependent tasks. */
public final class TaskOutput {
    private final List<Map<String, String>> records;
    private final Path stagedCsvFile;
    private final long rowCount;
    private final List<Map<String, Object>> rejectedRows;
    private final Map<String, Object> metrics;
    private final String outputFile;
    private final String message;
    private final List<String> headers;

    public TaskOutput(List<Map<String, String>> records, List<Map<String, Object>> rejectedRows,
                      Map<String, Object> metrics, String outputFile, String message) {
        this(records, rejectedRows, metrics, outputFile, message,
                records == null || records.isEmpty() ? List.of() : new ArrayList<>(records.get(0).keySet()));
    }

    public TaskOutput(List<Map<String, String>> records, List<Map<String, Object>> rejectedRows,
                      Map<String, Object> metrics, String outputFile, String message, List<String> headers) {
        this.records = copyRecords(records);
        this.stagedCsvFile = null;
        this.rowCount = this.records.size();
        this.rejectedRows = copyMaps(rejectedRows);
        this.metrics = Collections.unmodifiableMap(new LinkedHashMap<>(metrics == null ? Map.of() : metrics));
        this.outputFile = outputFile;
        this.message = Objects.toString(message, "Task completed");
        this.headers = Collections.unmodifiableList(new ArrayList<>(headers == null ? List.of() : headers));
    }

    private TaskOutput(Path stagedCsvFile, long rowCount, List<Map<String, String>> previewRecords,
                       List<Map<String, Object>> rejectedRows, Map<String, Object> metrics,
                       String outputFile, String message, List<String> headers) {
        this.stagedCsvFile = stagedCsvFile;
        this.rowCount = rowCount;
        this.records = copyRecords(previewRecords);
        this.rejectedRows = copyMaps(rejectedRows);
        this.metrics = Collections.unmodifiableMap(new LinkedHashMap<>(metrics == null ? Map.of() : metrics));
        this.outputFile = outputFile;
        this.message = Objects.toString(message, "Task completed");
        this.headers = Collections.unmodifiableList(new ArrayList<>(headers == null ? List.of() : headers));
    }

    public static TaskOutput fromStagedFile(Path stagedCsvFile, long rowCount, List<Map<String, String>> previewRecords,
                                            List<Map<String, Object>> rejectedRows, Map<String, Object> metrics,
                                            String outputFile, String message, List<String> headers) {
        return new TaskOutput(stagedCsvFile, rowCount, previewRecords, rejectedRows, metrics, outputFile, message, headers);
    }

    public boolean isStagedToDisk() { return stagedCsvFile != null; }
    public long getRowCount() { return rowCount; }
    public static Number countMetric(long count) {
        if (count <= Integer.MAX_VALUE) return Integer.valueOf((int) count);
        return Long.valueOf(count);
    }

    /**
     * Streams every record in this output without loading large disk-backed datasets into heap.
     */
    public void streamRecords(Consumer<Map<String, String>> consumer) throws IOException {
        Objects.requireNonNull(consumer, "consumer");
        if (stagedCsvFile == null) {
            for (Map<String, String> row : records) {
                consumer.accept(row);
            }
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(stagedCsvFile, StandardCharsets.UTF_8)) {
            CsvData.streamParse(reader, true, CsvData.DEFAULT_MAX_CELL_CHARS, consumer);
        }
    }

    public List<Map<String, String>> getRecords() {
        if (stagedCsvFile == null) return records;
        if (rowCount > 10_000) return records; // Bounded preview for very large datasets
        List<Map<String, String>> loaded = new ArrayList<>((int) rowCount);
        try {
            streamRecords(loaded::add);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read staged records", e);
        }
        return Collections.unmodifiableList(loaded);
    }

    public List<Map<String, String>> getPreviewRecords() { return records; }
    public List<Map<String, Object>> getRejectedRows() { return rejectedRows; }
    public Map<String, Object> getMetrics() { return metrics; }
    public String getOutputFile() { return outputFile; }
    public String getMessage() { return message; }
    public List<String> getHeaders() { return headers; }

    public static List<Map<String, String>> mutableRecords(List<Map<String, String>> input) {
        List<Map<String, String>> copy = new ArrayList<>();
        for (Map<String, String> row : input) copy.add(new LinkedHashMap<>(row));
        return copy;
    }

    private static List<Map<String, String>> copyRecords(List<Map<String, String>> rows) {
        List<Map<String, String>> copy = new ArrayList<>();
        if (rows != null) for (Map<String, String> row : rows) copy.add(Collections.unmodifiableMap(new LinkedHashMap<>(row)));
        return Collections.unmodifiableList(copy);
    }

    private static List<Map<String, Object>> copyMaps(List<Map<String, Object>> values) {
        List<Map<String, Object>> copy = new ArrayList<>();
        if (values != null) for (Map<String, Object> value : values) copy.add(Collections.unmodifiableMap(new LinkedHashMap<>(value)));
        return Collections.unmodifiableList(copy);
    }
}
