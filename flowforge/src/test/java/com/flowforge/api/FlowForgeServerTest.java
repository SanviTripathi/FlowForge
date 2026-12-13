package com.flowforge.api;

import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.Rule;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.nio.file.Files;
import java.net.InetSocketAddress;
import com.sun.net.httpserver.HttpServer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class FlowForgeServerTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static final String WORKFLOW = "{\"id\":\"wf-api\",\"name\":\"API workflow\",\"tasks\":[{\"id\":\"a\",\"name\":\"A\",\"type\":\"extract\"},{\"id\":\"b\",\"name\":\"B\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"a\",\"target\":\"b\"}]}";

    @Test public void createRunAndRestartRetainsWorkflowAndHistory() throws Exception {
        Path dir=temp.newFolder().toPath();
        FlowForgeServer first=new FlowForgeServer(0,dir); first.start();
        try {
            HttpResponse<String> created=request(first,"POST","/api/workflows",WORKFLOW);
            assertEquals(201,created.statusCode());
            HttpResponse<String> run=request(first,"POST","/api/workflows/wf-api/run", "{\"csv\":\"id,value\\n1,actual\\n\"}");
            assertEquals(201,run.statusCode()); assertTrue(run.body().contains("\"SUCCESS\""));
        } finally { first.stop(); }
        FlowForgeServer restarted=new FlowForgeServer(0,dir); restarted.start();
        try {
            assertEquals(200,request(restarted,"GET","/api/workflows/wf-api","").statusCode());
            HttpResponse<String> history=request(restarted,"GET","/api/runs","");
            assertEquals(200,history.statusCode()); assertTrue(history.body().contains("run-"));
        } finally { restarted.stop(); }
    }

    @Test public void deletingRunRemovesPersistentRecordAndOwnedOutputButPreservesInputsAndWorkflowAfterRestart() throws Exception {
        Path dir = temp.newFolder().toPath();
        Path originalInput = dir.resolve("original-input.csv");
        Files.writeString(originalInput, "id,value\n1,original\n");
        Path sharedOutput = dir.resolve("outputs").resolve("shared.csv");
        Files.createDirectories(sharedOutput.getParent());
        Files.writeString(sharedOutput, "keep,me\n");
        FlowForgeServer server = new FlowForgeServer(0, dir);
        server.start();
        String runId;
        Path generatedOutput;
        try {
            assertEquals(201, request(server, "POST", "/api/workflows", WORKFLOW).statusCode());
            HttpResponse<String> run = request(server, "POST", "/api/workflows/wf-api/run", "{\"csv\":\"id,value\\n1,actual\\n\"}");
            assertEquals(201, run.statusCode());
            com.fasterxml.jackson.databind.JsonNode runJson = new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body());
            runId = runJson.get("id").asText();
            generatedOutput = Path.of(runJson.get("outputFiles").get(0).asText());
            assertTrue(Files.exists(generatedOutput));

            // A malicious/stale record path outside outputs must never cause input deletion.
            Path runRecord = dir.resolve("runs").resolve(runId + ".json");
            Map<String, Object> record = new com.fasterxml.jackson.databind.ObjectMapper().readValue(runRecord.toFile(), Map.class);
            record.put("outputFiles", List.of(generatedOutput.toString(), originalInput.toString()));
            new com.fasterxml.jackson.databind.ObjectMapper().writeValue(runRecord.toFile(), record);

            HttpResponse<String> deleted = request(server, "DELETE", "/api/runs/" + runId, "");
            assertEquals(200, deleted.statusCode());
            assertTrue(deleted.body().contains("\"deleted\":true"));
            assertFalse(Files.exists(runRecord));
            assertFalse(Files.exists(generatedOutput));
            assertTrue(Files.exists(originalInput));
            assertTrue(Files.exists(sharedOutput));
            assertEquals(404, request(server, "GET", "/api/runs/" + runId, "").statusCode());
            assertEquals(200, request(server, "GET", "/api/workflows/wf-api", "").statusCode());
        } finally { server.stop(); }

        FlowForgeServer restarted = new FlowForgeServer(0, dir);
        restarted.start();
        try {
            assertEquals(404, request(restarted, "GET", "/api/runs/" + runId, "").statusCode());
            assertEquals("[]", request(restarted, "GET", "/api/runs", "").body());
            assertEquals(200, request(restarted, "GET", "/api/workflows/wf-api", "").statusCode());
            assertTrue(Files.exists(originalInput));
            assertTrue(Files.exists(sharedOutput));
        } finally { restarted.stop(); }
    }

    @Test public void clearingRunHistoryDeletesAllRecordsAndOwnedOutputsButKeepsWorkflowsAfterRestart() throws Exception {
        Path dir = temp.newFolder().toPath();
        Path unrelatedOutput = dir.resolve("outputs").resolve("unrelated.csv");
        Files.createDirectories(unrelatedOutput.getParent());
        Files.writeString(unrelatedOutput, "keep,this\n");
        FlowForgeServer server = new FlowForgeServer(0, dir);
        server.start();
        List<String> runIds = new java.util.ArrayList<>();
        List<Path> generatedOutputs = new java.util.ArrayList<>();
        try {
            assertEquals(201, request(server, "POST", "/api/workflows", WORKFLOW).statusCode());
            for (int i = 0; i < 2; i++) {
                HttpResponse<String> run = request(server, "POST", "/api/workflows/wf-api/run", "{\"csv\":\"id,value\\n" + i + ",actual\\n\"}");
                assertEquals(201, run.statusCode());
                com.fasterxml.jackson.databind.JsonNode runJson = new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body());
                runIds.add(runJson.get("id").asText());
                generatedOutputs.add(Path.of(runJson.get("outputFiles").get(0).asText()));
            }
            HttpResponse<String> cleared = request(server, "DELETE", "/api/runs", "");
            assertEquals(200, cleared.statusCode());
            assertTrue(cleared.body().contains("\"deletedCount\":2"));
            for (String id : runIds) {
                assertEquals(404, request(server, "GET", "/api/runs/" + id, "").statusCode());
                assertFalse(Files.exists(dir.resolve("runs").resolve(id + ".json")));
            }
            for (Path output : generatedOutputs) assertFalse(Files.exists(output));
            assertTrue(Files.exists(unrelatedOutput));
            assertEquals(200, request(server, "GET", "/api/workflows/wf-api", "").statusCode());
        } finally { server.stop(); }

        FlowForgeServer restarted = new FlowForgeServer(0, dir);
        restarted.start();
        try {
            assertEquals("[]", request(restarted, "GET", "/api/runs", "").body());
            assertEquals(200, request(restarted, "GET", "/api/workflows/wf-api", "").statusCode());
            assertTrue(Files.exists(unrelatedOutput));
        } finally { restarted.stop(); }
    }

    @Test public void rejectsCyclesAndUnknownTaskTypes() throws Exception {
        FlowForgeServer server=new FlowForgeServer(0,temp.newFolder().toPath()); server.start();
        try {
            String cyclic="{\"id\":\"cycle\",\"name\":\"Cycle\",\"tasks\":[{\"id\":\"a\",\"name\":\"A\",\"type\":\"extract\"},{\"id\":\"b\",\"name\":\"B\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"a\",\"target\":\"b\"},{\"source\":\"b\",\"target\":\"a\"}]}";
            assertEquals(400,request(server,"POST","/api/workflows",cyclic).statusCode());
            String unknown=WORKFLOW.replace("extract","arbitrary-code");
            assertEquals(400,request(server,"POST","/api/workflows",unknown).statusCode());
            assertEquals(400,request(server,"POST","/api/workflows","{").statusCode());
        } finally { server.stop(); }
    }

    @Test public void failedRunIsRecordedAndMarksDownstreamTasksSkipped() throws Exception {
        FlowForgeServer server=new FlowForgeServer(0,temp.newFolder().toPath()); server.start();
        try {
            String failing="{\"id\":\"failure\",\"name\":\"Failure path\",\"tasks\":[{\"id\":\"a\",\"name\":\"Fail\",\"type\":\"fail\",\"config\":{\"message\":\"expected failure\"}},{\"id\":\"b\",\"name\":\"Skipped\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"a\",\"target\":\"b\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",failing).statusCode());
            HttpResponse<String> run=request(server,"POST","/api/workflows/failure/run", "{\"csv\":\"id,value\\n1,actual\\n\"}");
            assertEquals(201,run.statusCode()); assertTrue(run.body().contains("expected failure")); assertTrue(run.body().contains("\"SKIPPED\""));
        } finally { server.stop(); }
    }

    @Test public void unsupportedHandlerIsRejectedWhenWorkflowIsSaved() throws Exception {
        FlowForgeServer server=new FlowForgeServer(0,temp.newFolder().toPath()); server.start();
        try {
            String workflow="{\"id\":\"unsupported\",\"name\":\"Unsupported integration\",\"tasks\":[{\"id\":\"sql\",\"name\":\"SQL query\",\"type\":\"sql\",\"config\":{\"query\":\"select 1\"}},{\"id\":\"load\",\"name\":\"Load\",\"type\":\"load\",\"config\":{\"endpoint\":\"local://outputs\"}}],\"dependencies\":[{\"source\":\"sql\",\"target\":\"load\"}]}";
            HttpResponse<String> response=request(server,"POST","/api/workflows",workflow);
            assertEquals(400,response.statusCode());
            assertTrue(response.body().contains("Unsupported task type: sql"));
        } finally { server.stop(); }
    }

    @Test public void unseenSchemasAndIndependentGraphsUseTheirOwnRulesAndOutputs() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        try {
            String first="{\"id\":\"survey\",\"name\":\"Survey normalization\",\"tasks\":[{\"id\":\"read\",\"name\":\"Read\",\"type\":\"extract\"},{\"id\":\"check\",\"name\":\"Check\",\"type\":\"validate\",\"config\":{\"rules\":[{\"operation\":\"required\",\"column\":\"response_code\"}]}},{\"id\":\"format\",\"name\":\"Format\",\"type\":\"transform\",\"config\":{\"rules\":[{\"operation\":\"uppercase\",\"column\":\"free_text\",\"target\":\"normalized_text\"}]}},{\"id\":\"save\",\"name\":\"Save\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"read\",\"target\":\"check\"},{\"source\":\"check\",\"target\":\"format\"},{\"source\":\"format\",\"target\":\"save\"}]}";
            String second="{\"id\":\"sensor\",\"name\":\"Sensor copy\",\"tasks\":[{\"id\":\"source\",\"name\":\"Source\",\"type\":\"extract\"},{\"id\":\"copy\",\"name\":\"Copy\",\"type\":\"transform\",\"config\":{\"rules\":[{\"operation\":\"trim\",\"column\":\"device-tag\",\"target\":\"clean-tag\"}]}},{\"id\":\"export\",\"name\":\"Export\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"source\",\"target\":\"copy\"},{\"source\":\"copy\",\"target\":\"export\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",first).statusCode());
            assertEquals(201,request(server,"POST","/api/workflows",second).statusCode());
            HttpResponse<String> runOne=request(server,"POST","/api/workflows/survey/run","{\"fileName\":\"survey.csv\",\"csv\":\"response_code,free_text,score\\nR1,  very useful  ,8\\n,missing code,3\\n\"}");
            assertEquals(201,runOne.statusCode()); assertTrue(runOne.body().contains("\"inputRows\":2")); assertTrue(runOne.body().contains("\"validRows\":1"));
            String idOne=new com.fasterxml.jackson.databind.ObjectMapper().readTree(runOne.body()).get("id").asText();
            String previewOne=request(server,"GET","/api/runs/"+idOne+"/output","").body();
            assertTrue(previewOne.contains("normalized_text")); assertTrue(previewOne.contains("VERY USEFUL")); assertFalse(previewOne.contains("device-tag"));
            HttpResponse<String> runTwo=request(server,"POST","/api/workflows/sensor/run","{\"fileName\":\"sensor.csv\",\"csv\":\"device-tag,reading,zone\\n  probe-7  ,0.018,west\\n\"}");
            assertEquals(201,runTwo.statusCode()); assertFalse(runTwo.body().contains("validRows"));
            String idTwo=new com.fasterxml.jackson.databind.ObjectMapper().readTree(runTwo.body()).get("id").asText();
            String previewTwo=request(server,"GET","/api/runs/"+idTwo+"/output","").body();
            assertTrue(previewTwo.contains("probe-7")); assertTrue(previewTwo.contains("clean-tag")); assertFalse(previewTwo.contains("normalized_text"));
        } finally { server.stop(); }
    }

    @Test public void successfulRunPersistsExecutionOrderResultsLogsAndStatuses() throws Exception {
        FlowForgeServer server=new FlowForgeServer(0,temp.newFolder().toPath()); server.start();
        try {
            String workflow="{\"id\":\"ordered\",\"name\":\"Ordered\",\"tasks\":[{\"id\":\"z\",\"name\":\"Last\",\"type\":\"load\"},{\"id\":\"a\",\"name\":\"First\",\"type\":\"extract\"}],\"dependencies\":[{\"source\":\"a\",\"target\":\"z\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",workflow).statusCode());
            HttpResponse<String> run=request(server,"POST","/api/workflows/ordered/run", "{\"csv\":\"id,value\\n1,actual\\n\"}");
            assertEquals(201,run.statusCode());
            assertTrue(run.body().contains("\"executionOrder\":[\"a\",\"z\"]"));
            assertTrue(run.body().contains("\"outcome\":\"COMPLETED\""));
            assertTrue(run.body().contains("\"message\":\"Task completed successfully\""));
            assertTrue(run.body().contains("\"status\":\"SUCCESS\""));
            Path outputDir=serverDataDir(server);
            try(var files=Files.list(outputDir.resolve("outputs"))) {
                Path output=files.findFirst().orElseThrow();
                assertEquals("id,value\r\n1,actual\r\n",Files.readString(output));
            }
            String runId=run.body().substring(run.body().indexOf("\"id\":\"run-")+6).split("\"",2)[0];
            assertEquals(200,request(server,"GET","/api/runs/"+runId,"").statusCode());
            String saved=request(server,"GET","/api/workflows/ordered","").body();
            assertTrue(saved.contains("\"status\":\"SUCCESS\""));
            assertTrue(saved.contains("\"outcome\":\"COMPLETED\""));
        } finally { server.stop(); }
    }

    @Test public void outputPreviewAndDownloadReturnTheGeneratedCsvAndRejectUnsafeOrMissingFiles() throws Exception {
        Path dir=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,dir); server.start();
        try {
            assertEquals(201,request(server,"POST","/api/workflows",WORKFLOW).statusCode());
            HttpResponse<String> run=request(server,"POST","/api/workflows/wf-api/run","{\"csv\":\"id,value\\n1,actual\\n2,second\\n\"}");
            String id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            HttpResponse<String> preview=request(server,"GET","/api/runs/"+id+"/output","");
            assertEquals(200,preview.statusCode()); assertTrue(preview.body().contains("\"rowCount\":2")); assertTrue(preview.body().contains("actual"));
            HttpResponse<String> download=request(server,"GET","/api/runs/"+id+"/output/download","");
            assertEquals(200,download.statusCode()); assertTrue(download.headers().firstValue("Content-Disposition").orElse("").contains("attachment"));
            assertEquals("id,value\r\n1,actual\r\n2,second\r\n",download.body());
            Path runRecord=dir.resolve("runs").resolve(id+".json");
            String saved=Files.readString(runRecord); String output= new com.fasterxml.jackson.databind.ObjectMapper().readTree(saved).get("outputFiles").get(0).asText();
            Files.delete(Path.of(output));
            assertEquals(404,request(server,"GET","/api/runs/"+id+"/output","").statusCode());
            assertEquals(404,request(server,"GET","/api/runs/"+id+"/output/download","").statusCode());
        } finally { server.stop(); }
    }

    @Test public void outputEndpointDoesNotServePathsOutsideOutputDirectory() throws Exception {
        Path dir=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,dir); server.start();
        try {
            assertEquals(201,request(server,"POST","/api/workflows",WORKFLOW).statusCode());
            HttpResponse<String> run=request(server,"POST","/api/workflows/wf-api/run","{\"csv\":\"id,value\\n1,actual\\n\"}");
            String id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            Path outside=dir.resolve("secret.csv"); Files.writeString(outside,"secret,data\\n");
            Path record=dir.resolve("runs").resolve(id+".json"); com.fasterxml.jackson.databind.ObjectMapper mapper=new com.fasterxml.jackson.databind.ObjectMapper();
            java.util.Map<String,Object> runRecord=mapper.readValue(record.toFile(),java.util.Map.class); runRecord.put("outputFiles",java.util.List.of(outside.toString())); mapper.writeValue(record.toFile(),runRecord);
            assertEquals(404,request(server,"GET","/api/runs/"+id+"/output","").statusCode());
        } finally { server.stop(); }
    }

    @Test public void sameEngineRunsDifferentSchemasAndWorkflowGraphsWithWorkflowDefinedRules() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        try {
            String students="{\"id\":\"students\",\"name\":\"Students\",\"tasks\":[{\"id\":\"read\",\"name\":\"Read students\",\"type\":\"extract\"},{\"id\":\"check\",\"name\":\"Check student rows\",\"type\":\"validate\",\"config\":{\"rules\":[{\"operation\":\"required\",\"column\":\"student_code\"},{\"operation\":\"min\",\"column\":\"gpa\",\"value\":0}]}},{\"id\":\"format\",\"name\":\"Format names\",\"type\":\"transform\",\"config\":{\"rules\":[{\"operation\":\"uppercase\",\"column\":\"full_name\",\"target\":\"display_name\"}]}},{\"id\":\"save\",\"name\":\"Save students\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"read\",\"target\":\"check\"},{\"source\":\"check\",\"target\":\"format\"},{\"source\":\"format\",\"target\":\"save\"}]}";
            String colleges="{\"id\":\"colleges\",\"name\":\"Colleges\",\"tasks\":[{\"id\":\"source\",\"name\":\"Read campuses\",\"type\":\"extract\"},{\"id\":\"export\",\"name\":\"Export campuses\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"source\",\"target\":\"export\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",students).statusCode());
            assertEquals(201,request(server,"POST","/api/workflows",colleges).statusCode());
            HttpResponse<String> first=request(server,"POST","/api/workflows/students/run","{\"fileName\":\"students.csv\",\"csv\":\"student_code,full_name,gpa\\nS-1,Ada,3.9\\nS-2,Grace,4.0\\nS-3,No GPA,missing\\n\"}");
            assertEquals(201,first.statusCode()); assertTrue(first.body().contains("\"inputRows\":3")); assertTrue(first.body().contains("\"validRows\":2")); assertTrue(first.body().contains("\"rejectedRowCount\":1"));
            String firstId=new com.fasterxml.jackson.databind.ObjectMapper().readTree(first.body()).get("id").asText();
            HttpResponse<String> firstPreview=request(server,"GET","/api/runs/"+firstId+"/output","");
            assertTrue(firstPreview.body().contains("display_name")); assertTrue(firstPreview.body().contains("ADA")); assertTrue(firstPreview.body().contains("GRACE"));
            HttpResponse<String> second=request(server,"POST","/api/workflows/colleges/run","{\"fileName\":\"campuses.csv\",\"csv\":\"campus_key,campus_label\\nC1,North\\nC2,South\\n\"}");
            assertEquals(201,second.statusCode()); assertTrue(second.body().contains("\"inputRows\":2")); assertTrue(second.body().contains("\"outputRows\":2")); assertFalse(second.body().contains("validRows"));
            String secondId=new com.fasterxml.jackson.databind.ObjectMapper().readTree(second.body()).get("id").asText();
            HttpResponse<String> secondPreview=request(server,"GET","/api/runs/"+secondId+"/output","");
            assertTrue(secondPreview.body().contains("campus_key")); assertTrue(secondPreview.body().contains("campus_label")); assertTrue(secondPreview.body().contains("North"));
        } finally { server.stop(); }
    }

    @Test public void headerOnlyCsvProducesAnEmptyButSchemaPreservingOutputPreview() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        try {
            String workflow="{\"id\":\"empty-data\",\"name\":\"Empty data\",\"tasks\":[{\"id\":\"read\",\"name\":\"Read\",\"type\":\"extract\"},{\"id\":\"write\",\"name\":\"Write\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"read\",\"target\":\"write\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",workflow).statusCode());
            HttpResponse<String> run=request(server,"POST","/api/workflows/empty-data/run","{\"csv\":\"asset_code,storage_zone\\n\"}");
            assertEquals(201,run.statusCode()); assertTrue(run.body().contains("\"outputRows\":0"));
            String id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            HttpResponse<String> preview=request(server,"GET","/api/runs/"+id+"/output","");
            assertEquals(200,preview.statusCode()); assertTrue(preview.body().contains("\"headers\":[\"asset_code\",\"storage_zone\"]")); assertTrue(preview.body().contains("\"rowCount\":0"));
        } finally { server.stop(); }
    }

    @Test public void validatesOrdersAndPublishesMetricsFromSubmittedCsv() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        try {
            String workflow="{\"id\":\"ecommerce\",\"name\":\"E-commerce\",\"tasks\":[{\"id\":\"fetch\",\"name\":\"Fetch Input Records\",\"type\":\"extract\"},{\"id\":\"validate\",\"name\":\"Validate & Clean Data\",\"type\":\"validate\",\"config\":{\"rules\":[{\"operation\":\"required\",\"column\":\"orderId\"},{\"operation\":\"positiveNumber\",\"column\":\"amount\"}]}},{\"id\":\"publish\",\"name\":\"Publish Metrics\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"fetch\",\"target\":\"validate\"},{\"source\":\"validate\",\"target\":\"publish\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",workflow).statusCode());
            String csv="orderId,customerId,amount,status\\nORD001,C101,1500,PAID\\nORD002,C102,2400,PAID\\nORD003,C103,-500,PAID\\nORD004,C104,1200,PENDING\\nORD005,C105,0,PAID\\n";
            HttpResponse<String> response=request(server,"POST","/api/workflows/ecommerce/run","{\"fileName\":\"orders.csv\",\"csv\":\""+csv+"\"}");
            assertEquals(201,response.statusCode()); assertTrue(response.body().contains("\"status\":\"SUCCESS\""));
            assertTrue(response.body().contains("\"validRows\":3")); assertTrue(response.body().contains("\"rejectedRowCount\":2")); assertFalse(response.body().contains("totalRevenue"));
            assertTrue(response.body(),response.body().contains("'amount' must be greater than zero")); assertTrue(response.body(),response.body().contains("\"inputFileName\":\"orders.csv\""));
            try(var files=Files.list(data.resolve("outputs"))){String output=Files.readString(files.findFirst().orElseThrow());assertTrue(output.contains("ORD001,C101,1500,PAID"));assertTrue(output.contains("ORD004,C104,1200,PENDING"));assertFalse(output.contains("ORD003"));assertFalse(output.contains("ORD005"));}
        } finally {server.stop();}
    }

    @Test public void processesOrdersCsvSchemaWithUnderscoreOrderIdAndRealRevenue() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        try {
            String workflow="{\"id\":\"orders-file\",\"name\":\"Orders\",\"tasks\":[{\"id\":\"fetch\",\"name\":\"Fetch Input Records\",\"type\":\"extract\"},{\"id\":\"clean\",\"name\":\"Validate & Clean Data\",\"type\":\"validate\",\"config\":{\"rules\":[{\"operation\":\"required\",\"column\":\"order_id\"},{\"operation\":\"positiveNumber\",\"column\":\"amount\"}]}},{\"id\":\"publish\",\"name\":\"Publish Metrics\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"fetch\",\"target\":\"clean\"},{\"source\":\"clean\",\"target\":\"publish\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",workflow).statusCode());
            String orders="order_id,customer,amount,status\\n101,Alice,500,pending\\n102,BOB,1200,shipped\\n103,Charlie,750,pending\\n";
            HttpResponse<String> response=request(server,"POST","/api/workflows/orders-file/run","{\"fileName\":\"orders.csv\",\"csv\":\""+orders+"\"}");
            assertEquals(201,response.statusCode());assertTrue(response.body().contains("\"validRows\":3"));assertTrue(response.body().contains("\"rejectedRowCount\":0"));assertFalse(response.body().contains("totalRevenue"));
            try(var files=Files.list(data.resolve("outputs"))){String output=Files.readString(files.findFirst().orElseThrow());assertTrue(output.contains("101,Alice,500,pending"));assertTrue(output.contains("102,BOB,1200,shipped"));assertTrue(output.contains("103,Charlie,750,pending"));}
        } finally {server.stop();}
    }

    @Test public void rejectsUnknownDependencyAndValidatesUnsavedDefinition() throws Exception {
        FlowForgeServer server=new FlowForgeServer(0,temp.newFolder().toPath()); server.start();
        try {
            String missing="{\"id\":\"missing\",\"name\":\"Missing ref\",\"tasks\":[{\"id\":\"a\",\"name\":\"A\",\"type\":\"extract\"}],\"dependencies\":[{\"source\":\"ghost\",\"target\":\"a\"}]}";
            assertEquals(400,request(server,"POST","/api/workflows",missing).statusCode());
            String valid="{\"id\":\"candidate\",\"name\":\"Candidate\",\"tasks\":[{\"id\":\"task\",\"name\":\"Task\",\"type\":\"extract\"}],\"dependencies\":[]}";
            assertEquals(200,request(server,"POST","/api/workflows/candidate/validate",valid).statusCode());
            assertEquals(404,request(server,"GET","/api/workflows/candidate","").statusCode());
        } finally { server.stop(); }
    }

    @Test public void rejectsHandlerSpecificIgnoredConfigurationAndMissingColumnsOnEmptyInput() throws Exception {
        FlowForgeServer server=new FlowForgeServer(0,temp.newFolder().toPath()); server.start();
        try {
            String ignored="{\"id\":\"bad-config\",\"name\":\"Bad config\",\"tasks\":[{\"id\":\"t\",\"name\":\"Transform\",\"type\":\"transform\",\"config\":{\"endpoint\":\"local://outputs\",\"rules\":[]}}]}";
            HttpResponse<String> rejected=request(server,"POST","/api/workflows",ignored);
            assertEquals(400,rejected.statusCode()); assertTrue(rejected.body().contains("does not support configuration field 'endpoint'"));
            String snakeCaseTimeout="{\"id\":\"bad-timeout\",\"name\":\"Bad timeout\",\"tasks\":[{\"id\":\"t\",\"name\":\"Transform\",\"type\":\"transform\",\"config\":{\"timeout_sec\":5,\"rules\":[]}}]}";
            HttpResponse<String> invalidTimeout=request(server,"POST","/api/workflows",snakeCaseTimeout);
            assertEquals(400,invalidTimeout.statusCode()); assertTrue(invalidTimeout.body().contains("Unsupported task configuration field: timeout_sec"));
            String badColumn="{\"id\":\"bad-column\",\"name\":\"Bad column\",\"tasks\":[{\"id\":\"read\",\"name\":\"Read\",\"type\":\"extract\"},{\"id\":\"check\",\"name\":\"Check\",\"type\":\"validate\",\"config\":{\"rules\":[{\"operation\":\"required\",\"column\":\"not_in_schema\"}]}}],\"dependencies\":[{\"source\":\"read\",\"target\":\"check\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",badColumn).statusCode());
            HttpResponse<String> run=request(server,"POST","/api/workflows/bad-column/run","{\"csv\":\"sample_code,value\\n\"}");
            assertEquals(201,run.statusCode()); assertTrue(run.body().contains("Validation column not found: not_in_schema")); assertTrue(run.body().contains("\"status\":\"FAILED\""));
        } finally { server.stop(); }
    }

    @Test public void executesBranchedGraphAndPersistsEachBranchOutput() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        try {
            String graph="{\"id\":\"branches\",\"name\":\"Two output branches\",\"tasks\":[{\"id\":\"read\",\"name\":\"Read\",\"type\":\"extract\"},{\"id\":\"upper\",\"name\":\"Uppercase\",\"type\":\"transform\",\"config\":{\"rules\":[{\"operation\":\"uppercase\",\"column\":\"signal label\",\"target\":\"upper label\"}]}},{\"id\":\"trim\",\"name\":\"Trim\",\"type\":\"transform\",\"config\":{\"rules\":[{\"operation\":\"trim\",\"column\":\"signal label\",\"target\":\"trimmed label\"}]}},{\"id\":\"upper-out\",\"name\":\"Save uppercase\",\"type\":\"load\"},{\"id\":\"trim-out\",\"name\":\"Save trimmed\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"read\",\"target\":\"upper\"},{\"source\":\"read\",\"target\":\"trim\"},{\"source\":\"upper\",\"target\":\"upper-out\"},{\"source\":\"trim\",\"target\":\"trim-out\"}]}";
            assertEquals(201,request(server,"POST","/api/workflows",graph).statusCode());
            HttpResponse<String> run=request(server,"POST","/api/workflows/branches/run","{\"csv\":\"signal label,amplitude\\n  pulse A  ,0.4\\n\"}");
            assertEquals(201,run.statusCode()); assertTrue(run.body().contains("\"status\":\"SUCCESS\""));
            String runId=new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            String upper=request(server,"GET","/api/runs/"+runId+"/output?index=0","").body();
            String trimmed=request(server,"GET","/api/runs/"+runId+"/output?index=1","").body();
            String firstOutput=upper.contains("upper label")?upper:trimmed;
            String secondOutput=firstOutput==upper?trimmed:upper;
            assertTrue(firstOutput.contains("upper label")); assertTrue(firstOutput.contains("  PULSE A  "));
            assertTrue(secondOutput.contains("trimmed label")); assertTrue(secondOutput.contains("pulse A"));
            assertFalse(firstOutput.contains("trimmed label")); assertFalse(secondOutput.contains("upper label"));
        } finally { server.stop(); }
    }

    @Test public void executesCsvWithRuntimeGeneratedColumnNames() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        try {
            String suffix=java.util.UUID.randomUUID().toString().replace("-","");
            String sourceColumn="field_"+suffix, outputColumn="derived_"+suffix;
            Map<String,Object> transformRule=Map.of("operation","uppercase","column",sourceColumn,"target",outputColumn);
            List<Map<String,Object>> tasks=List.of(
                    Map.of("id","read","name","Read","type","extract"),
                    Map.of("id","derive","name","Derive","type","transform","config",Map.of("rules",List.of(transformRule))),
                    Map.of("id","save","name","Save","type","load"));
            List<Map<String,Object>> dependencies=List.of(Map.of("source","read","target","derive"),Map.of("source","derive","target","save"));
            Map<String,Object> workflow=Map.of("id","runtime-schema","name","Runtime generated schema","tasks",tasks,"dependencies",dependencies);
            String body=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(workflow);
            assertEquals(201,request(server,"POST","/api/workflows",body).statusCode());
            String csv=sourceColumn+",other_"+suffix+"\nalpha,12\n";
            HttpResponse<String> run=request(server,"POST","/api/workflows/runtime-schema/run",new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("csv",csv,"fileName","generated.csv")));
            assertEquals(201,run.statusCode()); assertTrue(run.body().contains("\"status\":\"SUCCESS\""));
            String id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            String preview=request(server,"GET","/api/runs/"+id+"/output","").body();
            assertTrue(preview.contains(sourceColumn)); assertTrue(preview.contains(outputColumn)); assertTrue(preview.contains("ALPHA"));
        } finally { server.stop(); }
    }

    @Test public void emptyDraftCanBeConfiguredAndDeletedWhileRunHistorySurvivesRestart() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer first=new FlowForgeServer(0,data); first.start();
        String runId;
        try {
            String draft="{\"id\":\"draft\",\"name\":\"Draft graph\",\"description\":\"Configure tasks later\",\"tasks\":[],\"dependencies\":[]}";
            assertEquals(201,request(first,"POST","/api/workflows",draft).statusCode());
            assertEquals(400,request(first,"POST","/api/workflows/draft/validate","").statusCode());
            String configured="{\"id\":\"draft\",\"name\":\"Configured graph\",\"tasks\":[{\"id\":\"read\",\"name\":\"Read\",\"type\":\"extract\"},{\"id\":\"write\",\"name\":\"Write\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"read\",\"target\":\"write\"}]}";
            assertEquals(200,request(first,"PUT","/api/workflows/draft",configured).statusCode());
            HttpResponse<String> run=request(first,"POST","/api/workflows/draft/run","{\"csv\":\"field,reading\\nA,17\\n\"}");
            assertEquals(201,run.statusCode()); runId=new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            HttpResponse<String> deleted=request(first,"DELETE","/api/workflows/draft","");
            assertEquals(200,deleted.statusCode()); assertTrue(deleted.body().contains("\"runHistoryRetained\":true"));
            assertEquals(404,request(first,"GET","/api/workflows/draft","").statusCode());
            assertEquals(404,request(first,"DELETE","/api/workflows/draft","").statusCode());
            assertEquals(200,request(first,"GET","/api/runs/"+runId,"").statusCode());
        } finally { first.stop(); }
        FlowForgeServer restarted=new FlowForgeServer(0,data); restarted.start();
        try {
            assertEquals(404,request(restarted,"GET","/api/workflows/draft","").statusCode());
            assertEquals(200,request(restarted,"GET","/api/runs/"+runId,"").statusCode());
        } finally { restarted.stop(); }
    }

    @Test public void httpTaskUsesMockedRequestAndRunsWithoutCsvInput() throws Exception {
        System.setProperty("flowforge.http.allowLoopback", "true");
        AtomicInteger requests=new AtomicInteger();
        HttpServer mock=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        mock.createContext("/resource",exchange->{
            int attempt=requests.incrementAndGet();
            String requestBody=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            if(!"ok".equals(exchange.getRequestHeaders().getFirst("X-FlowForge")) || !requestBody.equals("payload") || !"sample=signal+value".equals(exchange.getRequestURI().getRawQuery())) {
                exchange.sendResponseHeaders(400,-1); exchange.close(); return;
            }
            byte[] response=(attempt==1?"temporary":"{\"result\":\"accepted\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(attempt==1?503:200,response.length);
            exchange.getResponseBody().write(response); exchange.close();
        });
        mock.start();
        FlowForgeServer server=new FlowForgeServer(0,temp.newFolder().toPath()); server.start();
        try {
            String url="http://127.0.0.1:"+mock.getAddress().getPort()+"/resource";
            Map<String,Object> config=Map.of("url",url,"method","POST","headers",Map.of("X-FlowForge","ok","Content-Type","text/plain"),"queryParams",Map.of("sample","signal value"),"body","payload","timeoutMs",2000,"retries",1,"retryDelayMs",1);
            Map<String,Object> task=Map.of("id","request","name","Request","type","http","config",config);
            String definition=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("id","http-run","name","Mocked HTTP","tasks",List.of(task),"dependencies",List.of()));
            assertEquals(201,request(server,"POST","/api/workflows",definition).statusCode());
            HttpResponse<String> run=request(server,"POST","/api/workflows/http-run/run","{}");
            assertEquals(201,run.statusCode()); assertTrue(run.body().contains("\"status\":\"SUCCESS\""));
            assertTrue(run.body().contains("\"httpStatus\":200")); assertTrue(run.body().contains("\"attempts\":2"));
            assertFalse(run.body().contains("inputRows")); assertFalse(run.body().contains("outputRows"));
            assertEquals(2,requests.get());
        } finally { server.stop(); mock.stop(0); System.clearProperty("flowforge.http.allowLoopback"); }
    }

    @Test public void finishingRunDoesNotOverwriteConcurrentWorkflowEdit() throws Exception {
        System.setProperty("flowforge.http.allowLoopback", "true");
        CountDownLatch requestStarted=new CountDownLatch(1),finishResponse=new CountDownLatch(1);
        HttpServer mock=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        mock.createContext("/slow",exchange->{
            requestStarted.countDown();
            try { if(!finishResponse.await(5,TimeUnit.SECONDS)) { exchange.sendResponseHeaders(504,-1); exchange.close(); return; } }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); exchange.sendResponseHeaders(503,-1); exchange.close(); return; }
            byte[] response="ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        mock.start();
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        var pool=Executors.newSingleThreadExecutor();
        try {
            Map<String,Object> config=Map.of("url","http://127.0.0.1:"+mock.getAddress().getPort()+"/slow","timeoutMs",4000);
            Map<String,Object> task=Map.of("id","request","name","Request","type","http","config",config);
            Map<String,Object> definition=new java.util.LinkedHashMap<>();
            definition.put("id","concurrent-edit"); definition.put("name","Original"); definition.put("tasks",List.of(task)); definition.put("dependencies",List.of());
            com.fasterxml.jackson.databind.ObjectMapper mapper=new com.fasterxml.jackson.databind.ObjectMapper();
            assertEquals(201,request(server,"POST","/api/workflows",mapper.writeValueAsString(definition)).statusCode());
            var running=pool.submit(()->request(server,"POST","/api/workflows/concurrent-edit/run","{}"));
            assertTrue(requestStarted.await(2,TimeUnit.SECONDS));
            definition.put("name","Edited during run");
            assertEquals(200,request(server,"PUT","/api/workflows/concurrent-edit",mapper.writeValueAsString(definition)).statusCode());
            finishResponse.countDown();
            assertTrue(running.get(5,TimeUnit.SECONDS).body().contains("\"SUCCESS\""));
            String saved=request(server,"GET","/api/workflows/concurrent-edit","").body();
            assertTrue(saved.contains("Edited during run")); assertTrue(saved.contains("lastRunStatus"));
        } finally { finishResponse.countDown(); pool.shutdownNow(); server.stop(); mock.stop(0); System.clearProperty("flowforge.http.allowLoopback"); }
    }

    @Test public void csvOutputRoundTripsQuotedFieldsEscapesAndEmptyCells() throws Exception {
        Path data=temp.newFolder().toPath(); FlowForgeServer server=new FlowForgeServer(0,data); server.start();
        try {
            assertEquals(201,request(server,"POST","/api/workflows",WORKFLOW).statusCode());
            String multiline="multi-line"+System.lineSeparator()+"value";
            String csv="id,description,optional\n1,\"comma, and \"\"quotes\"\"\",\n2,\""+multiline+"\",present\n";
            HttpResponse<String> run=request(server,"POST","/api/workflows/wf-api/run",new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("csv",csv)));
            assertTrue(run.body().contains("\"SUCCESS\""));
            String id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(run.body()).get("id").asText();
            HttpResponse<String> preview=request(server,"GET","/api/runs/"+id+"/output","");
            assertEquals(preview.body(),200,preview.statusCode());
            var previewJson=new com.fasterxml.jackson.databind.ObjectMapper().readTree(preview.body());
            assertEquals(2,previewJson.get("rowCount").asInt());
            assertEquals("comma, and \"quotes\"",previewJson.get("rows").get(0).get("description").asText());
            assertEquals("",previewJson.get("rows").get(0).get("optional").asText());
            assertEquals(multiline,previewJson.get("rows").get(1).get("description").asText());
            HttpResponse<String> download=request(server,"GET","/api/runs/"+id+"/output/download","");
            assertEquals(200,download.statusCode()); assertTrue(download.body().contains("\"\"quotes\"\"")); assertTrue(download.body().contains("multi-line")); assertTrue(download.body().contains("value"));
            HttpResponse<String> empty=request(server,"POST","/api/workflows/wf-api/run","{\"csv\":\"\"}");
            assertEquals(201,empty.statusCode()); assertTrue(empty.body().contains("\"status\":\"FAILED\"")); assertTrue(empty.body().contains("CSV input is required"));
        } finally { server.stop(); }
    }

    @Test public void ssrfProtectionBlocksLoopbackPrivateAndCloudMetadataHosts() throws Exception {
        FlowForgeServer server = new FlowForgeServer(0, temp.newFolder().toPath());
        server.start();
        try {
            List<String> blockedUrls = List.of(
                    "http://localhost:8080/metrics",
                    "http://127.0.0.1:8080/admin",
                    "http://169.254.169.254/latest/meta-data",
                    "http://10.0.0.1/private-data",
                    "http://192.168.1.1/router"
            );
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            for (int i = 0; i < blockedUrls.size(); i++) {
                String blockedUrl = blockedUrls.get(i);
                Map<String, Object> task = Map.of(
                        "id", "http-" + i,
                        "name", "Fetch Remote",
                        "type", "http",
                        "config", Map.of("url", blockedUrl, "method", "GET")
                );
                Map<String, Object> wf = Map.of(
                        "id", "ssrf-" + i,
                        "name", "SSRF Workflow " + i,
                        "tasks", List.of(task),
                        "dependencies", List.of()
                );
                HttpResponse<String> response = request(server, "POST", "/api/workflows", mapper.writeValueAsString(wf));
                assertEquals("Blocked URL " + blockedUrl + " must be rejected", 400, response.statusCode());
                assertTrue("Error response must mention SSRF protection for " + blockedUrl, response.body().contains("SSRF protection"));
            }
        } finally {
            server.stop();
        }
    }

    @Test public void ssrfProtectionBlocksRedirectsToPrivateNetworks() throws Exception {
        System.setProperty("flowforge.http.allowLoopback", "true");
        HttpServer redirectServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        redirectServer.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().set("Location", "http://169.254.169.254/latest/meta-data");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        redirectServer.start();
        FlowForgeServer server = new FlowForgeServer(0, temp.newFolder().toPath());
        server.start();
        try {
            String url = "http://127.0.0.1:" + redirectServer.getAddress().getPort() + "/redirect";
            Map<String, Object> task = Map.of(
                    "id", "http-redirect",
                    "name", "HTTP Redirect Task",
                    "type", "http",
                    "config", Map.of("url", url, "method", "GET")
            );
            Map<String, Object> wf = Map.of(
                    "id", "wf-redirect",
                    "name", "SSRF Redirect Test",
                    "tasks", List.of(task),
                    "dependencies", List.of()
            );
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            assertEquals(201, request(server, "POST", "/api/workflows", mapper.writeValueAsString(wf)).statusCode());
            HttpResponse<String> run = request(server, "POST", "/api/workflows/wf-redirect/run", "{}");
            assertEquals(201, run.statusCode());
            assertTrue(run.body().contains("\"status\":\"FAILED\""));
            assertTrue(run.body().contains("SSRF protection"));
        } finally {
            server.stop();
            redirectServer.stop(0);
            System.clearProperty("flowforge.http.allowLoopback");
        }
    }

    @Test public void processesArbitraryEmployeeAndSalesDataSchemas() throws Exception {
        Path data = temp.newFolder().toPath();
        FlowForgeServer server = new FlowForgeServer(0, data);
        server.start();
        try {
            // 1. Employee workflow
            String employeeWorkflow = "{\"id\":\"emp-flow\",\"name\":\"Employee Normalization\",\"tasks\":[" +
                    "{\"id\":\"extract\",\"name\":\"Extract CSV\",\"type\":\"extract\"}," +
                    "{\"id\":\"val\",\"name\":\"Validate\",\"type\":\"validate\",\"config\":{\"rules\":[" +
                    "{\"operation\":\"required\",\"column\":\"emp_id\"}," +
                    "{\"operation\":\"positiveNumber\",\"column\":\"salary\"}," +
                    "{\"operation\":\"oneOf\",\"column\":\"dept\",\"values\":[\"eng\",\"sales\",\"ops\"]}" +
                    "]}}," +
                    "{\"id\":\"trans\",\"name\":\"Transform\",\"type\":\"transform\",\"config\":{\"rules\":[" +
                    "{\"operation\":\"uppercase\",\"column\":\"dept\",\"target\":\"dept_norm\"}" +
                    "]}}," +
                    "{\"id\":\"load\",\"name\":\"Save\",\"type\":\"load\"}" +
                    "],\"dependencies\":[" +
                    "{\"source\":\"extract\",\"target\":\"val\"}," +
                    "{\"source\":\"val\",\"target\":\"trans\"}," +
                    "{\"source\":\"trans\",\"target\":\"load\"}" +
                    "]}";
            assertEquals(201, request(server, "POST", "/api/workflows", employeeWorkflow).statusCode());
            String empCsv = "emp_id,first_name,salary,dept\nE101,John,95000,eng\nE102,Jane,-100,sales\nE103,Bob,82000,marketing\nE104,Alice,110000,ops\n";
            HttpResponse<String> runResp = request(server, "POST", "/api/workflows/emp-flow/run", "{\"csv\":\"" + empCsv.replace("\n", "\\n") + "\",\"fileName\":\"employees.csv\"}");
            assertEquals(201, runResp.statusCode());
            assertTrue(runResp.body().contains("\"validRows\":2"));
            assertTrue(runResp.body().contains("\"rejectedRowCount\":2"));

            // 2. Sales workflow
            String salesWorkflow = "{\"id\":\"sales-flow\",\"name\":\"Sales Records\",\"tasks\":[" +
                    "{\"id\":\"read\",\"name\":\"Read Sales\",\"type\":\"extract\"}," +
                    "{\"id\":\"filter\",\"name\":\"Validate Quantities\",\"type\":\"validate\",\"config\":{\"rules\":[" +
                    "{\"operation\":\"min\",\"column\":\"quantity\",\"value\":1}" +
                    "]}}," +
                    "{\"id\":\"save\",\"name\":\"Save Output\",\"type\":\"load\"}" +
                    "],\"dependencies\":[" +
                    "{\"source\":\"read\",\"target\":\"filter\"}," +
                    "{\"source\":\"filter\",\"target\":\"save\"}" +
                    "]}";
            assertEquals(201, request(server, "POST", "/api/workflows", salesWorkflow).statusCode());
            String salesCsv = "txn_id,sku,quantity,price\nT1,WIDGET-A,5,19.99\nT2,WIDGET-B,0,9.99\nT3,WIDGET-C,12,49.50\n";
            HttpResponse<String> salesRun = request(server, "POST", "/api/workflows/sales-flow/run", "{\"csv\":\"" + salesCsv.replace("\n", "\\n") + "\",\"fileName\":\"sales.csv\"}");
            assertEquals(201, salesRun.statusCode());
            assertTrue(salesRun.body().contains("\"validRows\":2"));
            assertTrue(salesRun.body().contains("\"rejectedRowCount\":1"));
        } finally {
            server.stop();
        }
    }

    @Test public void validateWorkflowCandidatesWithoutIdInPath() throws Exception {
        FlowForgeServer server = new FlowForgeServer(0, temp.newFolder().toPath());
        server.start();
        try {
            String validCandidate = "{\"id\":\"cand-1\",\"name\":\"Valid Candidate\",\"tasks\":[{\"id\":\"t1\",\"name\":\"T1\",\"type\":\"extract\"}],\"dependencies\":[]}";
            HttpResponse<String> validResp = request(server, "POST", "/api/workflows/validate", validCandidate);
            assertEquals(200, validResp.statusCode());
            assertTrue(validResp.body().contains("\"valid\":true"));

            String cyclicCandidate = "{\"id\":\"cand-2\",\"name\":\"Cyclic\",\"tasks\":[{\"id\":\"a\",\"name\":\"A\",\"type\":\"extract\"},{\"id\":\"b\",\"name\":\"B\",\"type\":\"load\"}],\"dependencies\":[{\"source\":\"a\",\"target\":\"b\"},{\"source\":\"b\",\"target\":\"a\"}]}";
            HttpResponse<String> cyclicResp = request(server, "POST", "/api/workflows/validate", cyclicCandidate);
            assertEquals(400, cyclicResp.statusCode());
            assertTrue(cyclicResp.body().contains("Circular dependency detected"));
        } finally {
            server.stop();
        }
    }

    @Test public void diagnosticsEndpointReturnsHealthAndSupportedHandlers() throws Exception {
        FlowForgeServer server = new FlowForgeServer(0, temp.newFolder().toPath());
        server.start();
        try {
            HttpResponse<String> response = request(server, "GET", "/api/diagnostics", "");
            assertEquals(200, response.statusCode());
            assertTrue(response.body().contains("\"engineVersion\":\"1.0-SNAPSHOT\""));
            assertTrue(response.body().contains("\"supportedHandlers\""));
            assertTrue(response.body().contains("\"workflows\""));
            assertTrue(response.body().contains("\"runs\""));
            assertTrue(response.body().contains("\"outputs\""));
        } finally {
            server.stop();
        }
    }

    private HttpResponse<String> request(FlowForgeServer server,String method,String path,String body) throws Exception {
        HttpRequest.Builder builder=HttpRequest.newBuilder(URI.create("http://localhost:"+server.getPort()+path));
        if(method.equals("GET")) builder.GET(); else builder.header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body));
        return CLIENT.send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
    private Path serverDataDir(FlowForgeServer server) throws Exception {
        var field=FlowForgeServer.class.getDeclaredField("dataDir"); field.setAccessible(true); return (Path)field.get(server);
    }
}
