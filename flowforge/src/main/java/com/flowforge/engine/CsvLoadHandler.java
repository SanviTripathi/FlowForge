package com.flowforge.engine;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Streams dependency records to a run-specific CSV in the configured local outputs directory. */
public final class CsvLoadHandler implements TaskHandler {
    private final Path dataDirectory;
    private final Path outputsRoot;

    public CsvLoadHandler(Path dataDirectory) {
        this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
        this.outputsRoot = this.dataDirectory.resolve("outputs").normalize();
    }

    @Override public String taskType() { return "load"; }

    @Override public void validateConfig(Map<String, Object> config) {
        TaskHandler.rejectUnsupportedFields(config, Set.of("endpoint"), taskType());
        if (config.containsKey("handler") || config.containsKey("command") || config.containsKey("query") || config.containsKey("parameters")) {
            throw new IllegalArgumentException("Load supports a local CSV destination only; warehouse parameters and scripts are not executed");
        }
        Object endpoint = config.get("endpoint");
        if (endpoint != null && !(endpoint instanceof String)) throw new IllegalArgumentException("Load endpoint must be a string");
        if (endpoint instanceof String value && !value.isBlank()) resolveDestination(value);
    }

    @Override public TaskOutput execute(TaskExecutionRequest request) throws Exception {
        TaskOutput upstream = request.requireSingleDependencyOutput();
        List<String> headers = new ArrayList<>(upstream.getHeaders());
        if (headers.isEmpty() && !upstream.getPreviewRecords().isEmpty()) {
            headers.addAll(upstream.getPreviewRecords().get(0).keySet());
        }
        if (headers.isEmpty()) throw new IllegalArgumentException("Cannot write CSV output without column headers");
        Path destination = resolveDestination(Objects.toString(request.getConfig().get("endpoint"), "local://outputs"));
        String safeTaskId = request.getTaskId().replaceAll("[^A-Za-z0-9_.-]", "_");
        Path outputFile = destination.resolve(request.getContext().getRunId() + "-" + safeTaskId + ".csv").normalize();
        if (!outputFile.startsWith(outputsRoot)) throw new IllegalArgumentException("Load output must remain under the configured outputs directory");

        Files.createDirectories(destination);
        Path temporary = Files.createTempFile(destination, ".flowforge-", ".tmp");
        final long[] written = {0};
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                CsvData.writeHeader(writer, headers);
                upstream.streamRecords(row -> {
                    try {
                        CsvData.writeRecord(writer, headers, row);
                        written[0]++;
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
            try { Files.move(temporary, outputFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temporary, outputFile, StandardCopyOption.REPLACE_EXISTING); }
        } finally {
            Files.deleteIfExists(temporary);
        }

        Map<String, Object> metrics = new LinkedHashMap<>(upstream.getMetrics());
        metrics.put("outputRows", TaskOutput.countMetric(written[0]));
        metrics.put("outputFile", outputFile.toString());
        if (upstream.isStagedToDisk()) {
            return TaskOutput.fromStagedFile(outputFile, written[0], upstream.getPreviewRecords(), upstream.getRejectedRows(),
                    metrics, outputFile.toString(), "Wrote " + written[0] + " rows to the local run CSV", headers);
        }
        return new TaskOutput(upstream.getRecords(), upstream.getRejectedRows(), metrics, outputFile.toString(),
                "Wrote " + written[0] + " rows to the local run CSV", headers);
    }

    private Path resolveDestination(String endpoint) {
        if (endpoint.isBlank()) endpoint = "local://outputs";
        if (!endpoint.startsWith("local://")) throw new IllegalArgumentException("Unsupported load destination '" + endpoint + "'; use local://outputs for local CSV output");
        String relative = endpoint.substring("local://".length());
        if (relative.isBlank()) relative = "outputs";
        Path destination = dataDirectory.resolve(relative).normalize();
        if (!destination.startsWith(outputsRoot)) throw new IllegalArgumentException("Local load destination must be under data/outputs");
        return destination;
    }
}
