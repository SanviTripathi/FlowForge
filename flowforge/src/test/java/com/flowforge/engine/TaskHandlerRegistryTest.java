package com.flowforge.engine;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.Assert.*;

public class TaskHandlerRegistryTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void registryResolvesOnlyRegisteredHandlersAndRejectsDuplicates() {
        TaskHandlerRegistry registry = TaskHandlerRegistry.csvHandlers(temp.getRoot().toPath());
        assertTrue(registry.supports("extract")); assertTrue(registry.supports("validate"));
        assertTrue(registry.supports("transform")); assertTrue(registry.supports("load"));
        assertTrue(registry.supports("http"));
        TaskHandler noop = new TaskHandler() {
            @Override public String taskType() { return "same"; }
            @Override public TaskOutput execute(TaskExecutionRequest request) { return new TaskOutput(List.of(), List.of(), Map.of(), null, ""); }
        };
        try { new TaskHandlerRegistry(List.of(noop, noop)); fail("duplicate handler must be rejected"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("Duplicate")); }
    }

    @Test public void handlersPassDependencyOutputsAndKeepRunContextsIsolated() throws Exception {
        Path data = temp.newFolder().toPath(); TaskHandlerRegistry registry = TaskHandlerRegistry.csvHandlers(data);
        String csv = "order_id,name,amount\nA,\" Alice \",100\n,Rejected,50\nB,bob,200\n";
        TaskExecutionContext first = new TaskExecutionContext("run-first", csv, "orders.csv");
        execute(first, registry, "extract", Map.of(), List.of());
        Map<String,Object> orderRules=Map.of("rules",List.of(Map.of("operation","required","column","order_id"),Map.of("operation","positiveNumber","column","amount")));
        execute(first, registry, "validate", orderRules, List.of("extract"));
        List<Map<String, Object>> rules = List.of(
                Map.of("operation", "trim", "column", "name"),
                Map.of("operation", "uppercase", "column", "name", "target", "upper"),
                Map.of("operation", "lowercase", "column", "name", "target", "lower"),
                Map.of("operation", "copy", "column", "order_id", "target", "id_copy"));
        Map<String, Object> transformConfig = Map.of("rules", rules);
        registry.validateConfig("transform", transformConfig);
        execute(first, registry, "transform", transformConfig, List.of("validate"));
        execute(first, registry, "load", Map.of("endpoint", "local://outputs"), List.of("transform"));

        TaskOutput result = first.getOutput("load");
        assertEquals(2, result.getRecords().size()); assertEquals("Alice", result.getRecords().get(0).get("name"));
        assertEquals("ALICE", result.getRecords().get(0).get("upper")); assertEquals("alice", result.getRecords().get(0).get("lower"));
        assertEquals("A", result.getRecords().get(0).get("id_copy")); assertEquals(1, result.getRejectedRows().size());
        assertEquals(2, result.getMetrics().get("validRows")); assertFalse(result.getMetrics().containsKey("totalRevenue"));
        assertNotNull(result.getOutputFile()); assertTrue(Files.readString(Path.of(result.getOutputFile())).contains("ALICE"));

        TaskExecutionContext second = new TaskExecutionContext("run-second", "order_id,name,amount\nC,Carol,7\n", "other.csv");
        execute(second, registry, "extract", Map.of(), List.of()); execute(second, registry, "validate", orderRules, List.of("extract"));
        execute(second, registry, "load", Map.of(), List.of("validate"));
        assertEquals(1, second.getOutput("load").getRecords().size());
        assertEquals(1, second.getOutput("load").getMetrics().get("validRows"));
        assertEquals(2, first.getOutput("load").getRecords().size());
        assertNotEquals(first.getOutput("load").getOutputFile(), second.getOutput("load").getOutputFile());
    }

    @Test public void rejectsInvalidRulesAndUnsupportedDestinations() {
        TaskHandlerRegistry registry = TaskHandlerRegistry.csvHandlers(temp.getRoot().toPath());
        try { registry.validateConfig("transform", Map.of("rules", List.of(Map.of("operation", "delete", "column", "x")))); fail("invalid operation accepted"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("unsupported operation")); }
        try { registry.validateConfig("load", Map.of("endpoint", "dw://warehouse/table")); fail("external load destination accepted"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("Unsupported load destination")); }
        try { registry.validateConfig("extract", Map.of("endpoint", "s3://bucket/orders.csv")); fail("external extract source accepted"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("Unsupported extract source")); }
        try { registry.validateConfig("validate", Map.of("handler", "custom.py")); fail("external validator config accepted"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("does not support configuration field 'handler'")); }
        try { registry.validateConfig("validate", Map.of("rules", List.of(Map.of("operation", "required", "column", "")))); fail("validation rule without a column accepted"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("requires a column")); }
        try { registry.validateConfig("validate", Map.of("rules", List.of(Map.of("operation", "min", "column", "gpa", "value", "high")))); fail("non-numeric minimum accepted"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("numeric value")); }
    }

    @Test public void loadFailureAndMissingDependencyOutputAreReported() throws Exception {
        Path data = temp.newFolder().toPath(); Path blocker = data.resolve("blocked"); Files.writeString(blocker, "file");
        CsvLoadHandler handler = new CsvLoadHandler(blocker);
        TaskExecutionContext context = new TaskExecutionContext("run-failure", "id,value\n1,x\n", "input.csv");
        TaskOutput upstream = new TaskOutput(List.of(Map.of("id", "1", "value", "x")), List.of(), Map.of(), null, "");
        TaskExecutionRequest request = new TaskExecutionRequest("load", Map.of(), Map.of("extract", upstream), context);
        try { handler.execute(request); fail("load should fail if outputs root cannot be created"); }
        catch (IOException expected) { }
        try { context.execute("validate", "validate", Map.of(), List.of("missing"), TaskHandlerRegistry.csvHandlers(data)); fail("missing dependency output accepted"); }
        catch (IllegalStateException expected) { assertTrue(expected.getMessage().contains("no completed task output")); }
    }

    private void execute(TaskExecutionContext context, TaskHandlerRegistry registry, String type,
                         Map<String, Object> config, List<String> dependencies) throws Exception {
        context.execute(type, type, config, dependencies, registry);
    }
}
