package com.flowforge.engine;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Mutable, run-scoped container for user input, temporary stage files, and task outputs. Never shared between runs. */
public final class TaskExecutionContext implements AutoCloseable {
    public static final int DEFAULT_MEMORY_ROW_LIMIT = Integer.getInteger(
            "flowforge.csv.memoryRowLimit",
            envInt("FLOWFORGE_MEMORY_ROW_LIMIT", 2000)
    );
    public static final int MAX_PREVIEW_ROWS = 200;

    private final String runId;
    private final String csvInput;
    private final Path csvInputFile;
    private final Path binaryInputFile;
    private final String inputFileName;
    private final Map<String, TaskOutput> outputs = new LinkedHashMap<>();
    private final List<Path> tempPaths = new ArrayList<>();
    private Path tempDir;

    public TaskExecutionContext(String runId, String csvInput, String inputFileName) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.csvInput = csvInput;
        this.csvInputFile = null;
        this.binaryInputFile = null;
        this.inputFileName = Objects.toString(inputFileName, "uploaded.csv");
    }

    public TaskExecutionContext(String runId, Path csvInputFile, String inputFileName) {
        this(runId, csvInputFile, null, inputFileName);
    }

    public TaskExecutionContext(String runId, Path csvInputFile, Path binaryInputFile, String inputFileName) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.csvInput = null;
        this.csvInputFile = csvInputFile;
        this.binaryInputFile = binaryInputFile;
        this.inputFileName = Objects.toString(inputFileName, "uploaded.csv");
    }

    public String getRunId() { return runId; }
    public String getCsvInput() { return csvInput; }
    public Path getCsvInputFile() { return csvInputFile; }
    public Path getBinaryInputFile() { return binaryInputFile; }
    public String getInputFileName() { return inputFileName; }

    public Reader openCsvInputReader() throws IOException {
        if (csvInputFile != null) {
            return Files.newBufferedReader(csvInputFile, StandardCharsets.UTF_8);
        }
        if (csvInput != null) {
            return new StringReader(csvInput);
        }
        throw new IllegalArgumentException("CSV input is required and cannot be empty");
    }

    public synchronized Path createStageFile(String taskId, String suffix) throws IOException {
        if (tempDir == null) {
            String safeRun = runId.replaceAll("[^A-Za-z0-9_.-]", "_");
            tempDir = Files.createTempDirectory("flowforge-" + safeRun + "-");
            tempPaths.add(tempDir);
        }
        String safeTask = taskId.replaceAll("[^A-Za-z0-9_.-]", "_");
        Path file = Files.createTempFile(tempDir, safeTask + "-", suffix);
        tempPaths.add(file);
        return file;
    }

    public RecordSink openRecordSink(String taskId, List<String> headers) {
        return new RecordSink(this, taskId, headers, DEFAULT_MEMORY_ROW_LIMIT);
    }

    public void execute(String taskId, String type, Map<String, Object> config,
                        List<String> dependencyIds, TaskHandlerRegistry registry) throws Exception {
        TaskHandler handler = registry.require(type);
        Map<String, TaskOutput> dependencies = new LinkedHashMap<>();
        synchronized (this) {
            for (String dependencyId : dependencyIds) {
                TaskOutput output = outputs.get(dependencyId);
                if (output == null) throw new IllegalStateException("Dependency '" + dependencyId + "' has no completed task output");
                dependencies.put(dependencyId, output);
            }
        }
        TaskOutput result = handler.execute(new TaskExecutionRequest(taskId, config, dependencies, this));
        if (result == null) throw new IllegalStateException("Task handler '" + type + "' returned no output");
        synchronized (this) { outputs.put(taskId, result); }
    }

    public synchronized TaskOutput getOutput(String taskId) { return outputs.get(taskId); }
    public synchronized Map<String, TaskOutput> getOutputs() { return Collections.unmodifiableMap(new LinkedHashMap<>(outputs)); }

    @Override
    public synchronized void close() {
        for (int i = tempPaths.size() - 1; i >= 0; i--) {
            try { Files.deleteIfExists(tempPaths.get(i)); } catch (IOException ignored) { }
        }
        tempPaths.clear();
        if (tempDir != null) {
            try { Files.deleteIfExists(tempDir); } catch (IOException ignored) { }
            tempDir = null;
        }
    }

    /** Bounded-memory record collector that seamlessly spills to a run-scoped CSV file for large datasets. */
    public static final class RecordSink implements AutoCloseable {
        private final TaskExecutionContext context;
        private final String taskId;
        private final List<String> headers;
        private final int memoryLimit;
        private final List<Map<String, String>> buffer = new ArrayList<>();
        private final List<Map<String, String>> preview = new ArrayList<>();
        private long rowCount = 0;
        private Path stageFile;
        private BufferedWriter writer;

        private RecordSink(TaskExecutionContext context, String taskId, List<String> headers, int memoryLimit) {
            this.context = context;
            this.taskId = taskId;
            this.headers = List.copyOf(headers);
            this.memoryLimit = Math.max(100, memoryLimit);
        }

        public void write(Map<String, String> row) throws IOException {
            rowCount++;
            if (preview.size() < MAX_PREVIEW_ROWS) {
                preview.add(new LinkedHashMap<>(row));
            }
            if (writer != null) {
                CsvData.writeRecord(writer, headers, row);
                return;
            }
            buffer.add(row);
            if (buffer.size() > memoryLimit) {
                spillToDisk();
            }
        }

        private void spillToDisk() throws IOException {
            stageFile = context.createStageFile(taskId, ".csv");
            writer = Files.newBufferedWriter(stageFile, StandardCharsets.UTF_8);
            CsvData.writeHeader(writer, headers);
            for (Map<String, String> item : buffer) {
                CsvData.writeRecord(writer, headers, item);
            }
            buffer.clear();
        }

        public long getRowCount() { return rowCount; }

        public TaskOutput finish(List<Map<String, Object>> rejectedRows, Map<String, Object> metrics,
                                 String outputFile, String message) throws IOException {
            close();
            if (stageFile != null) {
                return TaskOutput.fromStagedFile(stageFile, rowCount, preview, rejectedRows, metrics, outputFile, message, headers);
            }
            return new TaskOutput(buffer, rejectedRows, metrics, outputFile, message, headers);
        }

        @Override
        public void close() throws IOException {
            if (writer != null) {
                writer.close();
                writer = null;
            }
        }
    }

    private static int envInt(String name, int fallback) {
        String raw = System.getenv(name);
        if (raw == null || raw.isBlank()) return fallback;
        try { return Integer.parseInt(raw.trim()); } catch (NumberFormatException ignored) { return fallback; }
    }
}
