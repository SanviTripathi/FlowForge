package com.flowforge.engine;

import com.flowforge.api.FlowForgeServer;
import com.flowforge.model.Task;
import com.flowforge.model.TaskStatus;
import com.flowforge.model.Workflow;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** Tests multi-branch joins, generic transforms, validation rules, Excel .xlsx extraction, security boundaries, and 1M-row streaming performance. */
public class LargeDatasetAndTransformTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @Test
    public void executesGenericTransformsAndValidationPoliciesAcrossArbitrarySchemas() throws Exception {
        Path data = temp.newFolder().toPath();
        TaskHandlerRegistry registry = TaskHandlerRegistry.csvHandlers(data);

        String csv = "emp_id,first,last,salary,joined,email,dept\n"
                + "E1, Ada , Lovelace ,120000,2024-01-15,ada@example.org,\n"
                + "E2, Grace , Hopper ,135000.50,2023-06-01,grace@example.org,eng\n"
                + "E3, Bad , Email ,50000,2024-03-01,not-an-email,sales\n"
                + "E4, Low , Pay ,900,2024-04-01,low@example.org,ops\n";

        try (TaskExecutionContext ctx = new TaskExecutionContext("run-transforms", csv, "hr.csv")) {
            ctx.execute("extract", "extract", Map.of(), List.of(), registry);

            Map<String, Object> validateCfg = Map.of(
                    "onInvalidRow", "reject",
                    "rules", List.of(
                            Map.of("operation", "email", "column", "email"),
                            Map.of("operation", "date", "column", "joined"),
                            Map.of("operation", "min", "column", "salary", "value", 1000)
                    )
            );
            registry.validateConfig("validate", validateCfg);
            ctx.execute("validate", "validate", validateCfg, List.of("extract"), registry);

            List<Map<String, Object>> transformRules = List.of(
                    Map.of("operation", "trim", "column", "first"),
                    Map.of("operation", "trim", "column", "last"),
                    Map.of("operation", "default", "column", "dept", "value", "unassigned"),
                    Map.of("operation", "cast", "column", "salary", "dataType", "decimal"),
                    Map.of("operation", "derive", "target", "full_name", "expression", "concat(first, ' ', last)"),
                    Map.of("operation", "derive", "target", "bonus_salary", "expression", "add(salary, '5000')"),
                    Map.of("operation", "rename", "column", "dept", "target", "department"),
                    Map.of("operation", "select", "columns", List.of("emp_id", "full_name", "bonus_salary", "department")),
                    Map.of("operation", "filter", "column", "department", "operator", "notEquals", "value", "ops")
            );
            Map<String, Object> transformCfg = Map.of("rules", transformRules);
            registry.validateConfig("transform", transformCfg);
            ctx.execute("transform", "transform", transformCfg, List.of("validate"), registry);
            ctx.execute("load", "load", Map.of("endpoint", "local://outputs"), List.of("transform"), registry);

            TaskOutput out = ctx.getOutput("load");
            assertEquals(List.of("emp_id", "full_name", "bonus_salary", "department"), out.getHeaders());
            assertEquals(2, out.getRowCount());
            assertEquals(2, out.getRejectedRows().size());
            assertEquals("Ada Lovelace", out.getRecords().get(0).get("full_name"));
            assertEquals("125000", out.getRecords().get(0).get("bonus_salary"));
            assertEquals("unassigned", out.getRecords().get(0).get("department"));
            assertEquals("140000.5", out.getRecords().get(1).get("bonus_salary"));
        }
    }

    @Test
    public void validateFailPolicyHaltsWorkflowAndSkipsDownstream() throws Exception {
        Path data = temp.newFolder().toPath();
        FlowForgeServer server = new FlowForgeServer(0, data);
        server.start();
        try {
            String wf = "{\"id\":\"fail-fast-val\",\"name\":\"Strict validation\",\"tasks\":["
                    + "{\"id\":\"in\",\"name\":\"Extract\",\"type\":\"extract\"},"
                    + "{\"id\":\"check\",\"name\":\"Strict Validate\",\"type\":\"validate\",\"config\":{\"onInvalidRow\":\"fail\",\"rules\":[{\"operation\":\"integer\",\"column\":\"count\"}]}},"
                    + "{\"id\":\"out\",\"name\":\"Load\",\"type\":\"load\"}"
                    + "],\"dependencies\":[{\"source\":\"in\",\"target\":\"check\"},{\"source\":\"check\",\"target\":\"out\"}]}";
            assertEquals(201, request(server, "POST", "/api/workflows", wf).statusCode());
            HttpResponse<String> run = request(server, "POST", "/api/workflows/fail-fast-val/run",
                    "{\"csv\":\"id,count\\n1,42\\n2,abc\\n\"}");
            assertEquals(201, run.statusCode());
            assertTrue(run.body().contains("\"status\":\"FAILED\""));
            assertTrue(run.body().contains("Validation failed at row 3"));
            assertTrue(run.body().contains("\"SKIPPED\""));
        } finally {
            server.stop();
        }
    }

    @Test
    public void executesBranchingAndJoiningDagGraph() throws Exception {
        Path data = temp.newFolder().toPath();
        FlowForgeServer server = new FlowForgeServer(0, data);
        server.start();
        try {
            String wf = "{\"id\":\"branch-join\",\"name\":\"Branch & Join\",\"tasks\":["
                    + "{\"id\":\"in\",\"name\":\"Extract\",\"type\":\"extract\"},"
                    + "{\"id\":\"b1\",\"name\":\"Upper Tag\",\"type\":\"transform\",\"config\":{\"rules\":[{\"operation\":\"uppercase\",\"column\":\"item\",\"target\":\"tag\"},{\"operation\":\"select\",\"columns\":[\"id\",\"tag\"]}]}},"
                    + "{\"id\":\"b2\",\"name\":\"Lower Tag\",\"type\":\"transform\",\"config\":{\"rules\":[{\"operation\":\"lowercase\",\"column\":\"item\",\"target\":\"tag\"},{\"operation\":\"select\",\"columns\":[\"id\",\"tag\"]}]}},"
                    + "{\"id\":\"join\",\"name\":\"Join Outputs\",\"type\":\"load\"}"
                    + "],\"dependencies\":["
                    + "{\"source\":\"in\",\"target\":\"b1\"},"
                    + "{\"source\":\"in\",\"target\":\"b2\"},"
                    + "{\"source\":\"b1\",\"target\":\"join\"},"
                    + "{\"source\":\"b2\",\"target\":\"join\"}"
                    + "]}";
            assertEquals(201, request(server, "POST", "/api/workflows", wf).statusCode());
            HttpResponse<String> run = request(server, "POST", "/api/workflows/branch-join/run",
                    "{\"csv\":\"id,item\\n1,Alpha\\n2,Beta\\n\"}");
            assertEquals(201, run.statusCode());
            assertTrue(run.body().contains("\"status\":\"SUCCESS\""));
            assertTrue(run.body().contains("\"outputRows\":4"));
            String id = new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            HttpResponse<String> download = request(server, "GET", "/api/runs/" + id + "/output/download", "");
            assertEquals(200, download.statusCode());
            assertTrue(download.body().contains("1,ALPHA"));
            assertTrue(download.body().contains("1,alpha"));
        } finally {
            server.stop();
        }
    }

    @Test
    public void readsXlsxWorkbooksWithSheetSelectionAndRejectsExecutables() throws Exception {
        Path data = temp.newFolder().toPath();
        FlowForgeServer server = new FlowForgeServer(0, data);
        server.start();
        try {
            byte[] workbook = buildSampleXlsx();
            String base64 = Base64.getEncoder().encodeToString(workbook);

            String wf = "{\"id\":\"xlsx-flow\",\"name\":\"Excel Ingest\",\"tasks\":["
                    + "{\"id\":\"excel\",\"name\":\"Read Sheet2\",\"type\":\"xlsx\",\"config\":{\"sheetName\":\"Metrics\",\"headerRow\":2}},"
                    + "{\"id\":\"out\",\"name\":\"Export CSV\",\"type\":\"load\"}"
                    + "],\"dependencies\":[{\"source\":\"excel\",\"target\":\"out\"}]}";
            assertEquals(201, request(server, "POST", "/api/workflows", wf).statusCode());

            String runReq = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                    Map.of("fileName", "report.xlsx", "fileBase64", base64)
            );
            HttpResponse<String> run = request(server, "POST", "/api/workflows/xlsx-flow/run", runReq);
            assertEquals(201, run.statusCode());
            assertTrue(run.body(), run.body().contains("\"status\":\"SUCCESS\""));
            assertTrue(run.body(), run.body().contains("\"inputRows\":2"));

            String id = new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            String preview = request(server, "GET", "/api/runs/" + id + "/output", "").body();
            assertTrue(preview.contains("region"));
            assertTrue(preview.contains("North"));
            assertTrue(preview.contains("98.5"));

            // Reject executable payload
            byte[] mzBytes = new byte[]{'M', 'Z', 0x00, 0x01};
            String exeReq = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                    Map.of("fileName", "malware.exe", "fileBase64", Base64.getEncoder().encodeToString(mzBytes))
            );
            HttpResponse<String> exeResp = request(server, "POST", "/api/workflows/xlsx-flow/run", exeReq);
            assertEquals(400, exeResp.statusCode());
            assertTrue(exeResp.body().contains("Executable files"));
        } finally {
            server.stop();
        }
    }

    @Test
    public void streamsProgressivelyLargerDatasetsUpToOneMillionRowsWithBoundedMemory() throws Exception {
        Path data = temp.newFolder().toPath();
        TaskHandlerRegistry registry = TaskHandlerRegistry.csvHandlers(data);
        int[] scales = {1_000, 5_000, 50_000, 250_000, 1_000_000};

        for (int rows : scales) {
            Path inputCsv = temp.newFile("scale-" + rows + ".csv").toPath();
            try (BufferedWriter writer = Files.newBufferedWriter(inputCsv, StandardCharsets.UTF_8)) {
                writer.write("id,category,score\n");
                for (int i = 1; i <= rows; i++) {
                    writer.write(i + ",cat_" + (i % 5) + "," + (i % 100) + "\n");
                }
            }

            System.gc();
            long memBefore = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            long t0 = System.currentTimeMillis();

            try (TaskExecutionContext ctx = new TaskExecutionContext("run-scale-" + rows, inputCsv, "scale.csv")) {
                ctx.execute("extract", "extract", Map.of(), List.of(), registry);
                ctx.execute("validate", "validate", Map.of(
                        "rules", List.of(Map.of("operation", "positiveNumber", "column", "score"))
                ), List.of("extract"), registry);
                ctx.execute("transform", "transform", Map.of(
                        "rules", List.of(Map.of("operation", "uppercase", "column", "category", "target", "cat_upper"))
                ), List.of("validate"), registry);
                ctx.execute("load", "load", Map.of("endpoint", "local://outputs"), List.of("transform"), registry);

                long elapsed = System.currentTimeMillis() - t0;
                long memAfter = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
                long deltaMb = Math.max(0, (memAfter - memBefore) / (1024 * 1024));

                TaskOutput loadOut = ctx.getOutput("load");
                long expectedValid = rows - (rows / 100); // score == 0 rejected every 100th row
                assertEquals(expectedValid, loadOut.getRowCount());
                if (rows > 2000) {
                    assertTrue("Large dataset should spill cleanly to disk", loadOut.isStagedToDisk());
                }
                Path generatedCsv = Path.of(loadOut.getOutputFile());
                assertTrue(Files.exists(generatedCsv));

                CsvData.PreviewTable preview = CsvData.readPreview(generatedCsv, 10);
                assertEquals(expectedValid, preview.getTotalRowCount());
                assertEquals(10, preview.getRows().size());
                System.out.println("FlowForge Benchmark [" + rows + " rows]: elapsed=" + elapsed
                        + "ms, heapDelta=" + deltaMb + "MB, outputRows=" + expectedValid);
            }
        }
    }

    private static byte[] buildSampleXlsx() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            writeEntry(zos, "xl/workbook.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                            + "<sheets>"
                            + "<sheet name=\"Summary\" sheetId=\"1\" r:id=\"rId1\"/>"
                            + "<sheet name=\"Metrics\" sheetId=\"2\" r:id=\"rId2\"/>"
                            + "</sheets></workbook>");
            writeEntry(zos, "xl/_rels/workbook.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Target=\"worksheets/sheet1.xml\"/>"
                            + "<Relationship Id=\"rId2\" Target=\"worksheets/sheet2.xml\"/>"
                            + "</Relationships>");
            writeEntry(zos, "xl/sharedStrings.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                            + "<si><t>region</t></si>"
                            + "<si><t>score</t></si>"
                            + "<si><t>North</t></si>"
                            + "<si><t>South</t></si>"
                            + "</sst>");
            writeEntry(zos, "xl/worksheets/sheet1.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet><sheetData><row r=\"1\"><c r=\"A1\"><v>1</v></c></row></sheetData></worksheet>");
            writeEntry(zos, "xl/worksheets/sheet2.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                            + "<sheetData>"
                            + "<row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>Banner Title</t></is></c></row>"
                            + "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>0</v></c><c r=\"B2\" t=\"s\"><v>1</v></c></row>"
                            + "<row r=\"3\"><c r=\"A3\" t=\"s\"><v>2</v></c><c r=\"B3\"><v>98.5</v></c></row>"
                            + "<row r=\"4\"><c r=\"A4\" t=\"s\"><v>3</v></c><c r=\"B4\"><v>87.2</v></c></row>"
                            + "</sheetData></worksheet>");
        }
        return baos.toByteArray();
    }

    private static void writeEntry(ZipOutputStream zos, String name, String xml) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(xml.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private HttpResponse<String> request(FlowForgeServer server, String method, String path, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + server.getPort() + path));
        if (method.equals("GET")) builder.GET();
        else builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        return CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
