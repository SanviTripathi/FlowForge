# FlowForge

FlowForge is a local, configurable workflow and ETL engine with a Java API and React/Vite editor. Workflow definitions and run history are persisted as JSON beneath the configured data directory. CSV output files are written under its `outputs/` directory.

## Runtime capabilities

The runtime registers `extract`, `xlsx`, `validate`, `transform`, `load`, `http`, and the test-only `fail` handler. The first five process CSV/XLSX data; handlers are registered in `TaskHandlerRegistry.csvHandlers(dataDirectory)` and exposed by `/api/diagnostics`:

- `extract` reads the CSV selected for a run. The CSV header defines the schema; quoted delimiters, escaped quotes, multiline fields, and Unicode are parsed; a header-only file is a valid zero-row input.
- `xlsx` streams a selected worksheet from an `.xlsx` OOXML workbook, with optional `sheetName` or 1-based `sheetIndex` and `headerRow`. Legacy `.xls` is not supported.
- `validate` applies the task's optional `rules` array to arbitrary columns. Supported operations are `required`, `number`, `integer`, `positiveNumber`, `min`, `max`, `minLength`, `maxLength`, `matches`, `oneOf`, `email`, and `date`. Rules use `column`; threshold/pattern rules use `value`; `oneOf` uses `values`. With no rules, rows pass through.
- `transform` supports `uppercase`, `lowercase`, `trim`, `copy`, `rename`, `select`, `reorder`, `default`, `cast`, `filter`, and `derive`; see `CsvTransformHandler` for accepted rule fields and filter operators. Transformations are applied in order.
- `load` writes its input records and schema to a run-specific CSV in `outputs/`, including header-only output for zero records.
- `http` issues a configured HTTP request and publishes `statusCode`, `contentType`, serialized response headers, and response body as one downstream record. It supports methods GET, POST, PUT, PATCH, DELETE, and HEAD; string headers and query parameters; a request body; `timeoutMs` (100–120000, default 5000); `retries` (0–5, default 0); and `retryDelayMs` (0–30000, default 250). Network failures and server responses of 5xx are retried; non-2xx responses fail the task. HTTP-only workflows do not require CSV input. Outbound requests are protected against SSRF: loopback, link-local, cloud metadata (169.254.169.254), private ranges (10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16), carrier NAT, and unsafe redirects are rejected.

Tasks execute according to a deterministic topological plan, with up to the configured `FLOWFORGE_MAX_CONCURRENT_TASKS` (default up to four) independent tasks running concurrently. A failed task blocks dependent tasks; already scheduled independent branches can finish. CSV data handlers require exactly one direct upstream data output, and `extract` is a root input task. Joins with multiple upstream data outputs are not supported by current handlers. HTTP has its own enforced timeout and retry settings; CSV tasks have no retry or timeout settings. Shell, SQL, Python, model, report, and remote storage execution are not implemented; unsupported task types and config fields are rejected when a workflow is saved or validated. The `fail` handler is reserved for deterministic failure-path checks. Empty workflows can be saved as drafts, but validation and execution require at least one task.

CSV uploads are capped at 128 MiB by default (`FLOWFORGE_MAX_UPLOAD_BYTES`); individual CSV cells default to a 2,000,000 character limit (`FLOWFORGE_MAX_CELL_CHARS`). Large task outputs spill to temporary CSV files after the configured in-memory row threshold (`-Dflowforge.csv.memoryRowLimit=...`, default 2,000). Temporary stage files are scoped to a run and removed after execution. XLSX XML parts are parsed with external entities disabled and a per-entry decompressed-size limit.

Run summaries include per-task results, status, dependency order, logs, and actual output file references. A run may have multiple load outputs; use `?index=N` on the preview or download endpoint to select one. When a graph has multiple terminal branches, the run-level row summary describes the last terminal task in deterministic topological order; inspect per-task results and output files for each branch. CSV rejection row numbers are logical record numbers: the header is record 1 and the first data record is record 2, including when a quoted field contains line breaks.

Run history is stored persistently under `data/runs` across restarts and is never automatically expired. `DELETE /api/runs/{id}` removes one run, and `DELETE /api/runs` explicitly clears history; generated outputs are removed only when they are inside the managed outputs folder, match the run-specific filename, and are not referenced by another run. Original inputs and unreferenced/shared files are preserved. Deleting a workflow removes only its definition and retains associated history and artifacts; run history remains available by run ID after workflow deletion.

## Run locally (Windows PowerShell)

From the project root, start the backend:

```powershell
cd flowforge
..\mvn.cmd org.codehaus.mojo:exec-maven-plugin:3.5.0:java "-Dexec.mainClass=com.flowforge.api.FlowForgeServer"
```

In another terminal, start the frontend:

```powershell
cd frontend
npm.cmd run dev
```

Open `http://localhost:5173`; the API listens on `http://localhost:8080/api`. Set `FLOWFORGE_PORT` or `FLOWFORGE_DATA_DIR` in the backend environment to change the port or persistence directory.

## API and output

- `GET/POST /api/workflows` list and create definitions.
- `GET/PUT /api/workflows/{id}` read and edit definitions.
- `POST /api/workflows/{id}/validate` validate task types, configuration, references, and cycles.
- `POST /api/workflows/{id}/run` execute with JSON fields `csv` and optional `fileName`.
- `GET /api/runs` and `GET /api/runs/{id}` read persisted run history.
- `GET /api/runs/{id}/output?index=N` previews generated CSV; append `/download` to download it.
- `GET /api/diagnostics` reports registered handlers and data-directory availability.

## Checks

From `flowforge/`, run `..\mvn.cmd clean test`. From `frontend/`, run `npm.cmd test` for the graph mutation suite and `npm.cmd run build` (which runs the TypeScript check before the production bundle). The recorded suite contains 64 backend tests and 9 frontend graph tests. The one-million-row benchmark verifies row counts and output previews; timings are local measurements rather than a performance guarantee.
