package com.flowforge.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flowforge.engine.WorkflowExecutionEngine;
import com.flowforge.engine.WorkflowExecutionResult;
import com.flowforge.engine.TaskExecutionContext;
import com.flowforge.engine.TaskHandlerRegistry;
import com.flowforge.engine.TaskOutput;
import com.flowforge.engine.CsvData;
import com.flowforge.model.Task;
import com.flowforge.model.TaskStatus;
import com.flowforge.model.Workflow;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Local JSON API and durable file store for FlowForge. */
public final class FlowForgeServer {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> EXECUTABLE_EXTENSIONS = Set.of(
            ".exe", ".dll", ".bat", ".cmd", ".ps1", ".msi", ".com", ".sh", ".vbs", ".scr"
    );

    private final Path dataDir;
    private final Path workflowsDir;
    private final Path runsDir;
    private final TaskHandlerRegistry taskHandlers;
    private final HttpServer server;

    public FlowForgeServer(int port, Path dataDir) throws IOException {
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.workflowsDir = this.dataDir.resolve("workflows");
        this.runsDir = this.dataDir.resolve("runs");
        this.taskHandlers = TaskHandlerRegistry.csvHandlers(this.dataDir);
        Files.createDirectories(workflowsDir);
        Files.createDirectories(runsDir);
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
    }

    public static long maxUploadBytes() {
        long sys = Long.getLong("flowforge.maxUploadBytes", -1L);
        if (sys > 0) return sys;
        String env = System.getenv("FLOWFORGE_MAX_UPLOAD_BYTES");
        if (env != null && !env.isBlank()) {
            try {
                long parsed = Long.parseLong(env.trim());
                if (parsed > 0) return parsed;
            } catch (NumberFormatException ignored) { }
        }
        return 128L * 1024L * 1024L; // 128 MB default
    }

    public static int maxParallelTasks() {
        int fallback = Math.min(4, Math.max(2, Runtime.getRuntime().availableProcessors()));
        String env = System.getenv("FLOWFORGE_MAX_CONCURRENT_TASKS");
        if (env != null && !env.isBlank()) {
            try {
                return Math.max(1, Math.min(16, Integer.parseInt(env.trim())));
            } catch (NumberFormatException ignored) { }
        }
        return fallback;
    }

    public void start() { server.start(); }
    public void stop() { server.stop(0); }
    public int getPort() { return server.getAddress().getPort(); }

    private void handle(HttpExchange x) throws IOException {
        x.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        x.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, X-File-Name, X-Input-Format");
        x.getResponseHeaders().set("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS");
        if (x.getRequestMethod().equals("OPTIONS")) { x.sendResponseHeaders(204, -1); return; }
        try {
            String path = x.getRequestURI().getPath();
            if (path == null || !path.startsWith("/api")) {
                respond(x, 404, error("Endpoint not found"));
                return;
            }
            String rel = path.equals("/api") ? "" : (path.startsWith("/api/") ? path.substring(5) : "");
            String[] p = rel.isEmpty() ? new String[0] : rel.split("/");
            String method = x.getRequestMethod();
            if (p.length == 1 && p[0].equals("workflows")) {
                if (method.equals("GET")) respond(x, 200, list(workflowsDir));
                else if (method.equals("POST")) {
                    Map<String, Object> w = readBody(x);
                    if (w.get("id") == null || w.get("id").toString().isBlank()) w.put("id", UUID.randomUUID().toString());
                    validateForSave(w);
                    if (load(workflowsDir, w.get("id").toString()).isPresent()) {
                        respond(x, 409, error("Workflow ID already exists"));
                        return;
                    }
                    w.putIfAbsent("updatedAt", Instant.now().toString());
                    save(workflowsDir, w.get("id").toString(), w);
                    respond(x, 201, w);
                } else respond(x, 405, error("Method not allowed"));
                return;
            }
            if (p.length == 2 && p[0].equals("workflows")) {
                if (p[1].equals("validate") && method.equals("POST")) {
                    Map<String, Object> candidate = readBody(x);
                    validate(candidate);
                    respond(x, 200, Map.of("valid", true, "message", "Workflow is valid"));
                    return;
                }
                if (!p[1].matches("[A-Za-z0-9_-]{1,100}")) {
                    respond(x, 400, error("Invalid workflow identifier"));
                    return;
                }
                Optional<Map<String, Object>> w = load(workflowsDir, p[1]);
                if (w.isEmpty()) { respond(x, 404, error("Workflow not found")); return; }
                if (method.equals("GET")) respond(x, 200, w.get());
                else if (method.equals("PUT")) {
                    Map<String, Object> updated = readBody(x);
                    updated.put("id", p[1]);
                    validateForSave(updated);
                    updated.put("updatedAt", Instant.now().toString());
                    save(workflowsDir, p[1], updated);
                    respond(x, 200, updated);
                } else if (method.equals("DELETE")) {
                    Files.deleteIfExists(workflowsDir.resolve(p[1] + ".json"));
                    respond(x, 200, Map.of("deleted", true, "id", p[1], "runHistoryRetained", true));
                } else respond(x, 405, error("Method not allowed"));
                return;
            }
            if (p.length == 3 && p[0].equals("workflows")) {
                if (!p[1].matches("[A-Za-z0-9_-]{1,100}")) {
                    respond(x, 400, error("Invalid workflow identifier"));
                    return;
                }
                if (method.equals("POST") && p[2].equals("validate")) {
                    byte[] body = readBoundedBytes(x.getRequestBody(), maxUploadBytes());
                    Map<String, Object> candidate = body.length == 0
                            ? load(workflowsDir, p[1]).orElseGet(LinkedHashMap::new)
                            : JSON.readValue(body, Map.class);
                    candidate.put("id", p[1]);
                    validate(candidate);
                    respond(x, 200, Map.of("valid", true, "message", "Workflow is valid"));
                    return;
                }
                Optional<Map<String, Object>> w = load(workflowsDir, p[1]);
                if (w.isEmpty()) { respond(x, 404, error("Workflow not found")); return; }
                if (method.equals("POST") && p[2].equals("run")) {
                    handleRunRequest(x, w.get());
                } else respond(x, 405, error("Method not allowed"));
                return;
            }
            if (p.length == 1 && p[0].equals("runs")) {
                if (method.equals("GET")) respond(x, 200, list(runsDir));
                else if (method.equals("DELETE")) {
                    List<Map<String, Object>> existingRuns = list(runsDir);
                    int deleted = 0;
                    try (DirectoryStream<Path> records = Files.newDirectoryStream(runsDir, "*.json")) {
                        for (Path record : records) {
                            if (Files.deleteIfExists(record)) deleted++;
                        }
                    }
                    int artifactsDeleted = 0;
                    for (Map<String, Object> run : existingRuns) {
                        artifactsDeleted += deleteRunArtifacts(run, existingRuns);
                    }
                    respond(x, 200, Map.of("deletedCount", deleted, "artifactsDeleted", artifactsDeleted));
                } else respond(x, 405, error("Method not allowed"));
                return;
            }
            if ((p.length == 1 || p.length == 2) && p[0].equals("diagnostics") && method.equals("GET")) {
                respond(x, 200, diagnostics());
                return;
            }
            if ((p.length == 3 || p.length == 4) && p[0].equals("runs") && p[2].equals("output") && method.equals("GET")) {
                if (p.length == 4 && !p[3].equals("download")) { respond(x, 404, error("Endpoint not found")); return; }
                if (!p[1].matches("[A-Za-z0-9_-]{1,100}")) { respond(x, 400, error("Invalid run identifier")); return; }
                Map<String, Object> run = load(runsDir, p[1]).orElse(null);
                if (run == null) { respond(x, 404, error("Run not found")); return; }
                int outputIndex = queryIntParam(x, "index", 0, 0, 1000);
                Path file = resolveRunOutput(run, outputIndex);
                if (file == null) { respond(x, 404, error("This run has no output CSV")); return; }
                if (!Files.exists(file)) { respond(x, 404, error("Output CSV file is missing")); return; }
                if (!Files.isRegularFile(file)) { respond(x, 404, error("Output CSV is unavailable")); return; }
                if (p.length == 4 && p[3].equals("download")) { respondFile(x, file); return; }
                int limit = queryIntParam(x, "limit", 200, 1, 1000);
                CsvData.PreviewTable preview = CsvData.readPreview(file, limit);
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("fileName", file.getFileName().toString());
                payload.put("path", file.toString());
                payload.put("headers", preview.getHeaders());
                payload.put("rows", preview.getRows());
                payload.put("rowCount", preview.getTotalRowCount());
                payload.put("previewRowCount", preview.getRows().size());
                payload.put("truncated", preview.isTruncated());
                respond(x, 200, payload);
                return;
            }
            if (p.length == 2 && p[0].equals("runs") && method.equals("GET")) {
                if (!p[1].matches("[A-Za-z0-9_-]{1,100}")) { respond(x, 400, error("Invalid run identifier")); return; }
                Optional<Map<String, Object>> r = load(runsDir, p[1]);
                respond(x, r.isPresent() ? 200 : 404, r.orElse(error("Run not found")));
                return;
            }
            if (p.length == 2 && p[0].equals("runs") && method.equals("DELETE")) {
                if (!p[1].matches("[A-Za-z0-9_-]{1,100}")) { respond(x, 400, error("Invalid run identifier")); return; }
                Optional<Map<String, Object>> run = load(runsDir, p[1]);
                if (run.isEmpty()) { respond(x, 404, error("Run not found")); return; }
                List<Map<String, Object>> otherRuns = list(runsDir).stream()
                        .filter(other -> !p[1].equals(Objects.toString(other.get("id"), ""))).toList();
                Files.deleteIfExists(runsDir.resolve(p[1] + ".json"));
                int artifactsDeleted = deleteRunArtifacts(run.get(), otherRuns);
                respond(x, 200, Map.of("deleted", true, "id", p[1], "artifactsDeleted", artifactsDeleted));
                return;
            }
            respond(x, 404, error("Endpoint not found"));
        } catch (PayloadTooLargeException e) {
            respond(x, 413, error(e.getMessage()));
        } catch (IllegalArgumentException | com.flowforge.dag.InvalidWorkflowException | com.flowforge.dag.CircularDependencyException e) {
            respond(x, 400, error(e.getMessage()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            respond(x, 400, error("Malformed JSON request"));
        } catch (Exception e) {
            respond(x, 500, error(e.getMessage() == null ? "Internal server error" : e.getMessage()));
        }
    }

    private void handleRunRequest(HttpExchange x, Map<String, Object> wfDef) throws IOException {
        String contentType = Objects.toString(x.getRequestHeaders().getFirst("Content-Type"), "application/json").toLowerCase(Locale.ROOT);
        String headerFileName = x.getRequestHeaders().getFirst("X-File-Name");
        String queryFileName = queryStringParam(x, "fileName");
        Path streamedFile = null;
        try {
            if (contentType.contains("application/json")) {
                Map<String, Object> req = readBody(x);
                String fileName = Objects.toString(req.get("fileName"),
                        Objects.toString(headerFileName, Objects.toString(queryFileName, "uploaded.csv")));
                rejectExecutableFilename(fileName);

                String csv = req.get("csv") instanceof String value ? value : null;
                String base64 = req.get("fileBase64") instanceof String value ? value : null;

                if (base64 != null && !base64.isBlank()) {
                    byte[] decoded;
                    try {
                        decoded = Base64.getDecoder().decode(base64);
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException("Invalid base64 file payload");
                    }
                    if (decoded.length > maxUploadBytes()) {
                        throw new PayloadTooLargeException("Uploaded file exceeds limit of " + maxUploadBytes() + " bytes");
                    }
                    rejectExecutableMagic(decoded);
                    streamedFile = Files.createTempFile("flowforge-upload-", ".bin");
                    Files.write(streamedFile, decoded);
                    if (requiresCsv(wfDef)) {
                        respond(x, 201, execute(wfDef, null, streamedFile, null, fileName));
                        return;
                    }
                    respond(x, 201, execute(wfDef, null, null, streamedFile, fileName));
                    return;
                }

                if (csv != null) {
                    rejectExecutableMagic(csv.getBytes(StandardCharsets.UTF_8));
                }
                if (csv == null && requiresCsv(wfDef)) {
                    respond(x, 400, error("This workflow contains an extract task; provide CSV data in the run request field 'csv'"));
                    return;
                }
                if (requiresXlsx(wfDef)) {
                    respond(x, 400, error("This workflow contains an xlsx task; upload an .xlsx file (fileBase64 or binary body)"));
                    return;
                }
                respond(x, 201, execute(wfDef, csv, null, null, fileName));
            } else {
                String defaultName = requiresXlsx(wfDef) ? "uploaded.xlsx" : "uploaded.csv";
                String fileName = Objects.toString(headerFileName, Objects.toString(queryFileName, defaultName));
                rejectExecutableFilename(fileName);
                streamedFile = Files.createTempFile("flowforge-upload-", ".dat");
                streamBoundedToFile(x.getRequestBody(), streamedFile, maxUploadBytes());
                byte[] prefix = readPrefix(streamedFile, 4);
                rejectExecutableMagic(prefix);
                boolean xlsx = requiresXlsx(wfDef)
                        || contentType.contains("spreadsheetml")
                        || fileName.toLowerCase(Locale.ROOT).endsWith(".xlsx");
                if (xlsx) {
                    respond(x, 201, execute(wfDef, null, null, streamedFile, fileName));
                } else {
                    respond(x, 201, execute(wfDef, null, streamedFile, null, fileName));
                }
            }
        } finally {
            if (streamedFile != null) {
                try { Files.deleteIfExists(streamedFile); } catch (IOException ignored) { }
            }
        }
    }

    private static void rejectExecutableFilename(String fileName) {
        if (fileName == null) return;
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        for (String ext : EXECUTABLE_EXTENSIONS) {
            if (lower.endsWith(ext)) {
                throw new IllegalArgumentException("Executable files (" + ext + ") are not supported data inputs and cannot be executed.");
            }
        }
    }

    private static void rejectExecutableMagic(byte[] bytes) {
        if (bytes != null && bytes.length >= 2 && bytes[0] == 'M' && bytes[1] == 'Z') {
            throw new IllegalArgumentException("Executable binaries (.exe/.dll) are rejected and cannot be executed.");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> readBody(HttpExchange x) throws IOException {
        byte[] bytes = readBoundedBytes(x.getRequestBody(), maxUploadBytes());
        return JSON.readValue(bytes, Map.class);
    }

    private static byte[] readBoundedBytes(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new PayloadTooLargeException("Request payload exceeds maximum allowed size of " + maxBytes + " bytes");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static void streamBoundedToFile(InputStream in, Path target, long maxBytes) throws IOException {
        byte[] buf = new byte[32 * 1024];
        long total = 0;
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(target))) {
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new PayloadTooLargeException("Uploaded file exceeds maximum allowed size of " + maxBytes + " bytes");
                }
                out.write(buf, 0, n);
            }
        }
    }

    private static byte[] readPrefix(Path file, int count) throws IOException {
        byte[] buf = new byte[count];
        try (InputStream in = Files.newInputStream(file)) {
            int read = in.read(buf);
            return read <= 0 ? new byte[0] : Arrays.copyOf(buf, read);
        }
    }

    private static final class PayloadTooLargeException extends RuntimeException {
        PayloadTooLargeException(String message) { super(message); }
    }

    @SuppressWarnings("unchecked")
    private Workflow makeWorkflow(Map<String, Object> d) {
        String id = string(d, "id"), name = string(d, "name");
        Workflow w = new Workflow(id, name, Objects.toString(d.get("description"), ""));
        Object rawTasks = d.get("tasks");
        if (!(rawTasks instanceof List<?>)) throw new IllegalArgumentException("tasks must be an array");
        for (Object obj : (List<?>) rawTasks) {
            if (!(obj instanceof Map<?, ?>)) throw new IllegalArgumentException("Each task must be an object");
            Map<?, ?> t = (Map<?, ?>) obj;
            String type = string((Map<String, Object>) t, "type");
            if (!taskHandlers.supports(type)) {
                throw new IllegalArgumentException("Unsupported task type: " + type + ". Available handlers: " + String.join(", ", taskHandlers.supportedTypes()));
            }
            String tid = string((Map<String, Object>) t, "id"), tn = string((Map<String, Object>) t, "name");
            String desc = Objects.toString(t.get("description"), "");
            if (t.containsKey("config") && t.get("config") != null && !(t.get("config") instanceof Map<?, ?>)) {
                throw new IllegalArgumentException("Task config must be an object");
            }
            Map<String, Object> config = t.get("config") instanceof Map<?, ?> c ? (Map<String, Object>) c : Map.of();
            validateConfig(config, type);
            w.addTask(new Task(tid, tn, desc, null));
        }
        Object rawDeps = d.get("dependencies");
        if (rawDeps != null && !(rawDeps instanceof List<?>)) throw new IllegalArgumentException("dependencies must be an array");
        if (rawDeps instanceof List<?>) {
            for (Object obj : (List<?>) rawDeps) {
                if (!(obj instanceof Map<?, ?>)) throw new IllegalArgumentException("Each dependency must be an object");
                Map<?, ?> dep = (Map<?, ?>) obj;
                w.addDependency(Objects.toString(dep.get("source"), null), Objects.toString(dep.get("target"), null));
            }
        }
        if (w.getTaskCount() > 0) w.validate();
        return w;
    }

    private void validate(Map<String, Object> d) {
        if (string(d, "name").isBlank()) throw new IllegalArgumentException("Workflow name is required");
        if (!string(d, "id").matches("[A-Za-z0-9_-]{1,100}")) throw new IllegalArgumentException("Workflow id must contain 1-100 letters, digits, underscores, or hyphens");
        Workflow workflow = makeWorkflow(d);
        workflow.validate();
    }

    private boolean requiresCsv(Map<String, Object> definition) {
        if (!(definition.get("tasks") instanceof List<?> tasks)) return false;
        return tasks.stream().anyMatch(task -> task instanceof Map<?, ?> map && "extract".equals(map.get("type")));
    }

    private boolean requiresXlsx(Map<String, Object> definition) {
        if (!(definition.get("tasks") instanceof List<?> tasks)) return false;
        return tasks.stream().anyMatch(task -> task instanceof Map<?, ?> map && "xlsx".equals(map.get("type")));
    }

    private void validateForSave(Map<String, Object> d) {
        if (string(d, "name").isBlank()) throw new IllegalArgumentException("Workflow name is required");
        if (!string(d, "id").matches("[A-Za-z0-9_-]{1,100}")) throw new IllegalArgumentException("Workflow id must contain 1-100 letters, digits, underscores, or hyphens");
        Workflow workflow = makeWorkflow(d);
        if (workflow.getTaskCount() > 0) workflow.validate();
    }

    private void validateConfig(Map<String, Object> c, String type) {
        Set<String> supported = Set.of(
                "handler", "query", "command", "endpoint", "env", "parameters", "message",
                "rules", "onInvalidRow",
                "url", "method", "headers", "queryParams", "body", "timeoutMs", "retries", "retryDelayMs",
                "sheetName", "sheetIndex", "headerRow"
        );
        for (String key : c.keySet()) {
            if (!supported.contains(key)) throw new IllegalArgumentException("Unsupported task configuration field: " + key);
        }
        for (String key : List.of("handler", "query", "command", "endpoint", "message", "url", "method", "body", "onInvalidRow", "sheetName")) {
            if (c.containsKey(key) && c.get(key) != null && !(c.get(key) instanceof String)) {
                throw new IllegalArgumentException(key + " must be a string");
            }
        }
        if (c.containsKey("env")) {
            if (!(c.get("env") instanceof Map<?, ?>)) throw new IllegalArgumentException("env must be an object");
            for (Object v : ((Map<?, ?>) c.get("env")).values()) if (!(v instanceof String)) throw new IllegalArgumentException("env values must be strings");
        }
        if (c.containsKey("parameters") && !(c.get("parameters") instanceof Map<?, ?>)) throw new IllegalArgumentException("parameters must be an object");
        if (c.containsKey("rules") && !(c.get("rules") instanceof List<?>)) throw new IllegalArgumentException("rules must be an array");
        taskHandlers.validateConfig(type, c);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> execute(Map<String, Object> definition, String csv, Path csvFile, Path binaryFile, String fileName) throws IOException {
        String runId = "run-" + UUID.randomUUID();
        Workflow wf = makeWorkflow(definition);
        Instant start = Instant.now();

        try (TaskExecutionContext context = csv != null
                ? new TaskExecutionContext(runId, csv, fileName)
                : new TaskExecutionContext(runId, csvFile, binaryFile, fileName)) {
            Map<String, Map<String, Object>> taskConfigs = new HashMap<>();
            for (Object raw : (List<?>) definition.get("tasks")) {
                Map<String, Object> td = (Map<String, Object>) raw;
                taskConfigs.put(td.get("id").toString(), td);
            }
            for (Task task : wf.getTasks().values()) {
                Map<String, Object> td = taskConfigs.get(task.getId());
                String type = td.get("type").toString();
                Map<String, Object> cfg = td.get("config") instanceof Map<?, ?> ? (Map<String, Object>) td.get("config") : Map.of();
                List<String> dependencies = new ArrayList<>(wf.getDag().getDependencies(task.getId()));
                task.setAction(() -> {
                    try {
                        context.execute(task.getId(), type, cfg, dependencies, taskHandlers);
                    } catch (Exception e) {
                        throw new RuntimeException(Objects.toString(e.getMessage(), e.getClass().getSimpleName()), e);
                    }
                });
            }

            List<Map<String, Object>> logs = new CopyOnWriteArrayList<>();
            Map<String, String> taskStartTimes = new ConcurrentHashMap<>();
            WorkflowExecutionResult result = new WorkflowExecutionEngine(false, maxParallelTasks())
                    .addListener(new com.flowforge.engine.TaskExecutionListener() {
                        private void log(Task task, String level, String message) {
                            logs.add(Map.of(
                                    "id", UUID.randomUUID().toString(),
                                    "timestamp", Instant.now().toString(),
                                    "level", level,
                                    "taskId", task.getId(),
                                    "message", message
                            ));
                        }
                        @Override public void onTaskStarted(Task task) {
                            taskStartTimes.put(task.getId(), Instant.now().toString());
                            log(task, "INFO", "Task started");
                        }
                        @Override public void onTaskCompleted(Task task) { log(task, "INFO", "Task completed successfully"); }
                        @Override public void onTaskFailed(Task task, String reason) { log(task, "ERROR", Objects.toString(reason, "Task failed")); }
                        @Override public void onTaskSkipped(Task task, String reason) { log(task, "WARN", Objects.toString(reason, "Task skipped")); }
                    }).execute(wf);
            Instant end = Instant.now();
            logs.sort(Comparator.comparing(entry -> Objects.toString(entry.get("timestamp"), "")));

            List<Map<String, Object>> records = new ArrayList<>();
            Map<String, Map<String, Object>> taskDefinitions = new HashMap<>();
            for (Object raw : (List<?>) definition.get("tasks")) {
                Map<String, Object> task = (Map<String, Object>) raw;
                taskDefinitions.put(task.get("id").toString(), task);
            }
            for (Task t : wf.getTasks().values()) {
                Map<String, Object> record = new LinkedHashMap<>();
                record.put("taskId", t.getId());
                record.put("taskName", t.getName());
                record.put("status", t.getStatus().name());
                record.put("startTime", taskStartTimes.get(t.getId()));
                record.put("durationMs", t.getExecutionTimeMs());
                record.put("errorMessage", t.getErrorMessage());
                Map<String, Object> taskDef = taskDefinitions.get(t.getId());
                String type = Objects.toString(taskDef.get("type"));
                TaskOutput output = context.getOutput(t.getId());
                Map<String, Object> taskResult;
                if (t.getStatus() == TaskStatus.SUCCESS && output != null) {
                    taskResult = taskSuccessResult(type, output);
                } else if (t.getStatus() == TaskStatus.FAILED) {
                    taskResult = Map.of("type", type, "outcome", "FAILED", "message", Objects.toString(t.getErrorMessage(), "Task failed"));
                } else if (t.getStatus() == TaskStatus.SKIPPED) {
                    taskResult = Map.of("type", type, "outcome", "SKIPPED", "message", Objects.toString(t.getErrorMessage(), "Skipped due to failed upstream dependency"));
                } else {
                    taskResult = null;
                }
                record.put("result", taskResult);
                taskDef.put("status", t.getStatus().name());
                taskDef.put("executionTimeMs", t.getExecutionTimeMs());
                taskDef.put("errorMessage", t.getErrorMessage());
                taskDef.put("result", taskResult);
                records.add(record);
            }

            TaskOutput finalOutput = null;
            List<String> terminalTaskIds = new ArrayList<>();
            for (String taskId : wf.getExecutionOrder()) {
                if (wf.getDag().getDependents(taskId).isEmpty()) terminalTaskIds.add(taskId);
            }
            for (String taskId : terminalTaskIds) {
                TaskOutput candidate = context.getOutput(taskId);
                if (candidate != null) finalOutput = candidate;
            }
            Map<String, Object> finalMetrics = finalOutput == null ? Map.of() : finalOutput.getMetrics();
            List<Map<String, Object>> rejected = finalOutput == null ? List.of() : finalOutput.getRejectedRows();
            List<TaskOutput> orderedOutputs = wf.getExecutionOrder().stream().map(context::getOutput).filter(Objects::nonNull).toList();
            boolean validationExecuted = orderedOutputs.stream().anyMatch(output -> output.getMetrics().containsKey("validRows"));
            List<String> outputFiles = orderedOutputs.stream().map(TaskOutput::getOutputFile).filter(Objects::nonNull).toList();

            Map<String, Object> run = new LinkedHashMap<>();
            run.put("id", runId);
            run.put("workflowId", wf.getId());
            run.put("workflowName", wf.getName());
            run.put("workflowVersion", Objects.toString(definition.get("version"), "v1"));
            run.put("status", result.isSuccessful() ? "SUCCESS" : "FAILED");
            run.put("triggeredBy", "local-user");
            run.put("startTime", start.toString());
            run.put("endTime", end.toString());
            run.put("durationMs", result.getDurationMs());

            boolean hasInputRows = context.getOutputs().values().stream().anyMatch(o -> o.getMetrics().containsKey("inputRows"));
            if (hasInputRows) {
                run.put("inputFileName", Path.of(Objects.toString(fileName, "uploaded.csv")).getFileName().toString());
                run.put("inputRows", orderedOutputs.stream()
                        .filter(o -> o.getMetrics().containsKey("inputRows"))
                        .mapToLong(o -> ((Number) o.getMetrics().get("inputRows")).longValue())
                        .findFirst().orElse(0L));
                if (finalOutput != null && (finalMetrics.containsKey("outputRows") || finalMetrics.containsKey("inputRows") || finalMetrics.containsKey("validRows"))) {
                    run.put("outputRows", finalOutput.getRowCount());
                }
            }
            if (finalMetrics.containsKey("validRows")) run.put("validRows", finalMetrics.get("validRows"));
            if (validationExecuted) {
                long rejCount = finalMetrics.get("rejectedRowCount") instanceof Number n ? n.longValue() : rejected.size();
                run.put("rejectedRowCount", rejCount);
                run.put("rejectedRows", rejected);
            }
            run.put("outputFiles", outputFiles);
            run.put("taskRecords", records);
            run.put("logs", logs);
            run.put("failedTaskId", result.getFailedTaskId());
            run.put("failureReason", result.getFailureReason());
            run.put("executionOrder", result.getExecutedTasks());
            save(runsDir, run.get("id").toString(), run);

            Optional<Map<String, Object>> latest = load(workflowsDir, wf.getId());
            if (latest.isPresent()) {
                Map<String, Object> latestDefinition = latest.get();
                latestDefinition.put("lastRunStatus", run.get("status"));
                latestDefinition.put("lastRunDurationMs", run.get("durationMs"));
                latestDefinition.put("lastRunAt", end.toString());
                if (Objects.equals(latestDefinition.get("updatedAt"), definition.get("updatedAt"))) {
                    Map<String, Map<String, Object>> executedById = new HashMap<>();
                    for (Map<String, Object> record : records) executedById.put(Objects.toString(record.get("taskId")), record);
                    if (latestDefinition.get("tasks") instanceof List<?> latestTasks) {
                        for (Object raw : latestTasks) {
                            if (raw instanceof Map<?, ?> rawTask) {
                                Map<String, Object> latestTask = (Map<String, Object>) rawTask;
                                Map<String, Object> record = executedById.get(Objects.toString(latestTask.get("id")));
                                if (record != null) {
                                    latestTask.put("status", record.get("status"));
                                    latestTask.put("executionTimeMs", record.get("durationMs"));
                                    latestTask.put("errorMessage", record.get("errorMessage"));
                                    latestTask.put("result", record.get("result"));
                                }
                            }
                        }
                    }
                }
                save(workflowsDir, wf.getId(), latestDefinition);
            }
            return run;
        }
    }

    private Map<String, Object> taskSuccessResult(String type, TaskOutput output) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put("outcome", "COMPLETED");
        result.put("message", output.getMessage());
        result.putAll(output.getMetrics());
        if (type.equals("http")) result.put("output", Map.of("headers", output.getHeaders(), "records", output.getPreviewRecords()));
        if (type.equals("validate") && !result.containsKey("rejectedRowCount")) result.put("rejectedRowCount", output.getRejectedRows().size());
        if (output.getOutputFile() != null) result.put("outputFile", output.getOutputFile());
        return result;
    }

    private String string(Map<String, Object> m, String key) { Object v = m.get(key); return v == null ? "" : v.toString().trim(); }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(Path dir) throws IOException {
        List<Map<String, Object>> a = new ArrayList<>();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, "*.json")) {
            for (Path p : s) {
                try {
                    a.add(JSON.readValue(p.toFile(), Map.class));
                } catch (IOException malformed) {
                    System.err.println("Ignoring malformed FlowForge record: " + p.getFileName());
                }
            }
        }
        a.sort(Comparator.comparing((Map<String, Object> v) -> Objects.toString(v.get("updatedAt"), Objects.toString(v.get("startTime"), ""))));
        Collections.reverse(a);
        return a;
    }

    @SuppressWarnings("unchecked")
    private Optional<Map<String, Object>> load(Path dir, String id) throws IOException {
        Path p = dir.resolve(id + ".json").normalize();
        if (!p.getParent().equals(dir.normalize()) || !Files.exists(p)) return Optional.empty();
        return Optional.of(JSON.readValue(p.toFile(), Map.class));
    }

    private void save(Path dir, String id, Object value) throws IOException {
        if (!id.matches("[A-Za-z0-9_-]{1,100}")) throw new IllegalArgumentException("Invalid record identifier");
        Path target = dir.resolve(id + ".json");
        Path tmp = Files.createTempFile(dir, ".record-", ".tmp");
        try {
            JSON.writeValue(tmp.toFile(), value);
            try { Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private Map<String, Object> error(String message) { return Map.of("error", Objects.toString(message, "Invalid request")); }

    private int queryIntParam(HttpExchange exchange, String key, int fallback, int min, int max) {
        String raw = queryStringParam(exchange, key);
        if (raw == null) return fallback;
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed < min) return -1;
            return Math.min(max, parsed);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private String queryStringParam(HttpExchange exchange, String key) {
        String query = exchange.getRequestURI().getRawQuery();
        if (query == null) return null;
        String prefix = key + "=";
        for (String item : query.split("&")) {
            if (item.startsWith(prefix)) {
                return URLDecoder.decode(item.substring(prefix.length()), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private Path resolveRunOutput(Map<String, Object> run, int index) throws IOException {
        Object raw = run.get("outputFiles");
        if (!(raw instanceof List<?> files) || index < 0 || index >= files.size() || !(files.get(index) instanceof String value)) return null;
        Path outputs = dataDir.resolve("outputs").toAbsolutePath().normalize();
        Path candidate = Path.of(value).toAbsolutePath().normalize();
        if (!candidate.startsWith(outputs)) return null;
        String runPrefix = Objects.toString(run.get("id"), "") + "-";
        if (!candidate.getFileName().toString().startsWith(runPrefix) || !candidate.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv")) return null;
        if (!Files.exists(candidate)) return candidate;
        if (!Files.isDirectory(outputs)) return null;
        Path real = candidate.toRealPath();
        return real.startsWith(outputs.toRealPath()) && real.getFileName().toString().startsWith(runPrefix) && real.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv") ? real : null;
    }

    private int deleteRunArtifacts(Map<String, Object> run, List<Map<String, Object>> otherRuns) {
        Object raw = run.get("outputFiles");
        if (!(raw instanceof List<?> files)) return 0;
        int deleted = 0;
        for (int i = 0; i < files.size(); i++) {
            try {
                Path artifact = resolveRunOutput(run, i);
                if (artifact == null || isReferencedByOtherRun(artifact, run, otherRuns)) continue;
                if (Files.deleteIfExists(artifact)) deleted++;
            } catch (IOException | RuntimeException ignored) {
                // Preserve the history deletion; an unsafe or unavailable artifact is left untouched.
            }
        }
        return deleted;
    }

    private boolean isReferencedByOtherRun(Path artifact, Map<String, Object> run, List<Map<String, Object>> otherRuns) {
        String runId = Objects.toString(run.get("id"), "");
        for (Map<String, Object> other : otherRuns) {
            if (runId.equals(Objects.toString(other.get("id"), ""))) continue;
            Object raw = other.get("outputFiles");
            if (!(raw instanceof List<?> files)) continue;
            for (int i = 0; i < files.size(); i++) {
                try {
                    Path otherArtifact = resolveRunOutput(other, i);
                    if (artifact.equals(otherArtifact)) return true;
                } catch (IOException | RuntimeException ignored) { }
            }
        }
        return false;
    }

    private Map<String, Object> diagnostics() throws IOException {
        Map<String, Object> checks = new LinkedHashMap<>();
        for (String name : List.of("workflows", "runs", "outputs")) {
            Path dir = dataDir.resolve(name);
            checks.put(name, Map.of("available", Files.isDirectory(dir) && Files.isWritable(dir), "path", dir.toString()));
        }
        Map<String, Object> limits = new LinkedHashMap<>();
        limits.put("maxUploadBytes", maxUploadBytes());
        limits.put("memoryRowLimit", TaskExecutionContext.DEFAULT_MEMORY_ROW_LIMIT);
        limits.put("maxCellChars", CsvData.DEFAULT_MAX_CELL_CHARS);
        limits.put("maxParallelTasks", maxParallelTasks());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("engineVersion", "1.0-SNAPSHOT");
        response.put("supportedHandlers", taskHandlers.supportedTypes());
        response.put("checks", checks);
        response.put("limits", limits);
        return response;
    }

    private void respondFile(HttpExchange x, Path file) throws IOException {
        String name = file.getFileName().toString().replaceAll("[^A-Za-z0-9_.-]", "_");
        long size = Files.size(file);
        x.getResponseHeaders().set("Content-Type", "text/csv; charset=utf-8");
        x.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name + "\"");
        x.sendResponseHeaders(200, size);
        try (var out = x.getResponseBody()) {
            Files.copy(file, out);
        }
    }

    private void respond(HttpExchange x, int status, Object body) throws IOException {
        byte[] bytes = JSON.writeValueAsBytes(body);
        x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        x.sendResponseHeaders(status, bytes.length);
        try (var out = x.getResponseBody()) { out.write(bytes); }
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("FLOWFORGE_PORT", "8080"));
        Path dir = Path.of(System.getenv().getOrDefault("FLOWFORGE_DATA_DIR", "data"));
        FlowForgeServer app = new FlowForgeServer(port, dir);
        app.start();
        System.out.println("FlowForge API listening on http://localhost:" + port + "/api (data: " + dir.toAbsolutePath() + ")");
    }
}
