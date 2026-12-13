# FlowForge

**FlowForge** is a developer-focused workflow orchestration and dependency execution platform. It provides a visual DAG (Directed Acyclic Graph) canvas, an embedded deterministic Java execution engine, configurable generic CSV data processing, and an SSRF-protected HTTP task execution engine.

---

## Architecture Overview

```
                      ┌──────────────────────────────────────────────┐
                      │             React / Vite Frontend            │
                      │  - @xyflow/react Visual DAG Canvas           │
                      │  - Task Inspector & JSON Config Editors      │
                      │  - Run History & Live Output CSV Previews    │
                      └──────────────────────┬───────────────────────┘
                                             │ HTTP REST (/api)
                                             ▼
                      ┌──────────────────────────────────────────────┐
                      │              Java Backend Engine             │
                      │  - com.sun.net.httpserver Embedded Server    │
                      │  - Directed Acyclic Graph (DAG) & Kahn's Algo│
                      │  - Parallel & Dependency-Aware Executor      │
                      │  - Task Handlers & SSRF Protection Engine    │
                      └──────────────────────┬───────────────────────┘
                                             │
                        ┌────────────────────┼────────────────────┐
                        ▼                    ▼                    ▼
               ┌─────────────────┐  ┌─────────────────┐  ┌─────────────────┐
               │ data/workflows/ │  │   data/runs/    │  │  data/outputs/  │
               │ Workflow Defs   │  │ Run Records     │  │ Generated CSVs  │
               └─────────────────┘  └─────────────────┘  └─────────────────┘
```

### 1. Backend Engine (`flowforge/`)
- **Runtime**: Java 17+, pure standard library with minimal dependencies (`jackson-databind` for JSON, `junit` for tests).
- **Embedded API Server**: Lightweight `HttpServer` serving `/api` with CORS support and thread pooling.
- **DAG Core**:
  - Deterministic topological ordering using Kahn's algorithm.
  - Full circular dependency detection with cycle path reporting.
  - Parallel executor utilizing `CompletableFuture` for independent branches up to system CPU parallelism.
  - Failure propagation: if an upstream task fails, downstream dependent tasks remain safely `PENDING`.
- **Durable File Persistence**:
  - Atomic writes (`.record-*.tmp` moved atomically to `.json`) preventing corruption during crashes.
  - Strict path sanitization against directory traversal (`[A-Za-z0-9_-]{1,100}`).
  - Workflow deletion removes `{id}.json` while permanently retaining execution logs and artifacts in `data/runs/` and `data/outputs/`.

### 2. Task Handlers
- **`extract`**: Ingests user-supplied CSV data at run time. Header row defines arbitrary schemas; zero-row header-only inputs are valid.
- **`validate`**: Validates arbitrary CSV columns against workflow-defined rules:
  - `required`: Column value cannot be blank.
  - `number`: Value must be a valid number.
  - `positiveNumber`: Value must be numeric and > 0.
  - `min`, `max`: Value must meet numeric thresholds.
  - `matches`: Regular expression validation.
  - `oneOf`: Value must match an explicit set of allowed string values.
  - Unmatched rows are partitioned into detailed rejection reports with logical row numbers.
- **`transform`**: Applies row-level string operations (`uppercase`, `lowercase`, `trim`, `copy`) with optional `target` column creation.
- **`load`**: Exports records to run-isolated CSV files in `data/outputs/{runId}-{taskId}.csv`.
- **`http`**: Executes outbound HTTP requests with headers, query parameters, body, timeouts (`timeoutMs`), retries (`retries`, `retryDelayMs`), and **SSRF Prevention**:
  - Blocks loopback addresses (`127.0.0.0/8`, `localhost`, `::1`).
  - Blocks link-local addresses (`169.254.0.0/16`, `fe80::/10`).
  - Blocks cloud metadata endpoints (`169.254.169.254`, `metadata.google.internal`).
  - Blocks private RFC-1918 ranges (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`).
  - Blocks Carrier-Grade NAT (`100.64.0.0/10`) and multicast/reserved IP ranges.
  - Disables blind automatic redirects (`HttpClient.Redirect.NEVER`) and inspects `Location` targets against SSRF rules before following.

### 3. Frontend Application (`frontend/`)
- **Stack**: React 18, TypeScript, Vite, Tailwind CSS, `@xyflow/react`, Lucide icons.
- **UI/UX Direction**: High-density dark graphite surfaces modeled after modern engineering platforms (Linear, Temporal).
- **Interactive Visual Canvas**:
  - Drag-and-drop nodes, smooth-step directed edges, minimap, zoom, and auto-layout.
  - Visual cycle detection: cycles are highlighted with amber alerts and warning edges.
  - In-canvas execution animations and live status badges.
- **Task Inspector**:
  - Deep configuration for task types, dependencies, JSON rules, and parameters.
- **Execution History & Output Viewer**:
  - Historical run browser with status filters.
  - Modal with task-by-task breakdown, execution durations, timestamps, and structured logs.
  - Inline CSV table preview and one-click file download.

---

## Getting Started (Windows)

### Prerequisites
- **Java 17+** (JDK 21 or 24 recommended)
- **Apache Maven 3.8+**
- **Node.js 18+** & **npm**

### 1. Build and Run the Backend
From the workspace root:
```powershell
# Run the automated backend test suite (64 tests)
mvn -f flowforge/pom.xml clean test

# Start the FlowForge server (default port 8080)
cd flowforge
mvn org.codehaus.mojo:exec-maven-plugin:3.5.0:java "-Dexec.mainClass=com.flowforge.api.FlowForgeServer"
```
The API listens on `http://localhost:8080/api` and stores state in `flowforge/data/` (configurable via `FLOWFORGE_PORT` and `FLOWFORGE_DATA_DIR`).

### 2. Build and Run the Frontend
In a separate terminal:
```powershell
cd frontend
npm.cmd install
npm.cmd run build    # Type-checks and builds production bundle
npm.cmd run dev      # Starts local development server on http://localhost:5173
```
Open [http://localhost:5173](http://localhost:5173) in your browser.

---

## REST API Specification

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/workflows` | List all saved workflow definitions. |
| `POST` | `/api/workflows` | Create a new workflow definition (validates DAG and ID). |
| `GET` | `/api/workflows/{id}` | Retrieve a specific workflow definition by ID. |
| `PUT` | `/api/workflows/{id}` | Update an existing workflow definition. |
| `DELETE` | `/api/workflows/{id}` | Delete a workflow definition; run history is preserved. |
| `POST` | `/api/workflows/validate` | Validate an unsaved workflow definition candidate. |
| `POST` | `/api/workflows/{id}/validate` | Validate an existing workflow DAG and task configs. |
| `POST` | `/api/workflows/{id}/run` | Execute a workflow. Body accepts `{ "csv": "...", "fileName": "..." }`. |
| `GET` | `/api/runs` | List execution run records. |
| `DELETE` | `/api/runs/{id}` | Delete one persisted run record and its exclusively associated generated output files. |
| `DELETE` | `/api/runs` | Explicitly clear all persisted run history and safely removable run-specific outputs. |
| `GET` | `/api/runs/{id}` | Retrieve run status, task timings, logs, and outputs. |
| `GET` | `/api/runs/{id}/output?index=N` | JSON preview of generated CSV file with parsed rows. |
| `GET` | `/api/runs/{id}/output/download?index=N` | Download raw CSV output file attachment. |
| `GET` | `/api/diagnostics` | System health, storage status, and registered handlers. |

---

## Verification and measured benchmark

The backend suite currently contains 64 JUnit tests across the API, DAG, execution engine, task registry, models, CSV transformations, and XLSX extraction. A clean run on Java 24 with Maven reported 64 passed, 0 failed, and 0 skipped. The frontend graph mutation suite reported 9 passed; `npm.cmd run build` type-checked and produced the Vite production bundle. The bundle currently triggers Vite's advisory that the main JavaScript chunk exceeds 500 kB.

The large dataset benchmark generates inputs locally and checks output row counts and preview contents. On the recorded Java 24 run, elapsed time and post-run heap delta were:

| Input rows | Output rows | Elapsed | Heap delta |
|---:|---:|---:|---:|
| 1,000 | 990 | 42 ms | 4 MB |
| 5,000 | 4,950 | 134 ms | 1 MB |
| 50,000 | 49,500 | 761 ms | 62 MB |
| 250,000 | 247,500 | 2,072 ms | 70 MB |
| 1,000,000 | 990,000 | 6,213 ms | 36 MB |

These are one local run's elapsed time and coarse heap snapshots, not a throughput guarantee or peak-memory measurement. The tests also cover generic headers, branch execution, skipped downstream tasks, API persistence and deletion, XLSX sheet selection, and output downloads. Browser interaction has not been automated; the live backend API smoke journey (create, insert task by updating its dependencies, save/reopen, run, preview/download, restart, and delete) was exercised separately.

The project includes 64 automated tests across:
- `FlowForgeServerTest`: REST API endpoints, SSRF protection, loopback/metadata blocking, redirect safety, generic schema processing (employees, students, sales), workflow deletion lifecycle, and output download security.
- `DirectedAcyclicGraphTest`: Kahn's topological sort, cycle detection, multi-parent DAGs.
- `WorkflowExecutionEngineTest`: Parallel execution, dependency gating, failure propagation.
- `TaskHandlerRegistryTest`: Registration, run isolation, rule validations.
- `TaskTest` & `WorkflowTest`: Model immutability, state transitions, and validation invariants.
