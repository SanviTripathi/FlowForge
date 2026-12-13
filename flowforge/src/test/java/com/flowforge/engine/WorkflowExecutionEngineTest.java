package com.flowforge.engine;

import com.flowforge.dag.CircularDependencyException;
import com.flowforge.model.Task;
import com.flowforge.model.TaskStatus;
import com.flowforge.model.Workflow;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class WorkflowExecutionEngineTest {

    @Test
    public void testSequentialSuccessfulExecution() {
        Workflow wf = new Workflow("wf-success", "Sequential Run");
        List<String> executionLog = new ArrayList<>();

        Task t1 = new Task("t1", "Task 1", () -> executionLog.add("t1"));
        Task t2 = new Task("t2", "Task 2", () -> executionLog.add("t2"));
        Task t3 = new Task("t3", "Task 3", () -> executionLog.add("t3"));

        wf.addTask(t1).addTask(t2).addTask(t3);
        wf.addDependency("t1", "t2");
        wf.addDependency("t2", "t3");

        WorkflowExecutionEngine engine = new WorkflowExecutionEngine();
        WorkflowExecutionResult result = engine.execute(wf);

        assertTrue(result.isSuccessful());
        assertEquals(List.of("t1", "t2", "t3"), executionLog);
        assertEquals(List.of("t1", "t2", "t3"), result.getExecutedTasks());
        assertNull(result.getFailedTaskId());

        assertEquals(TaskStatus.SUCCESS, wf.getTask("t1").getStatus());
        assertEquals(TaskStatus.SUCCESS, wf.getTask("t2").getStatus());
        assertEquals(TaskStatus.SUCCESS, wf.getTask("t3").getStatus());
    }

    @Test
    public void testTaskFailureHaltsExecutionAndProtectsDownstream() {
        Workflow wf = new Workflow("wf-failure", "Failure Run");
        List<String> executed = new ArrayList<>();

        Task t1 = new Task("t1", "Task 1", () -> executed.add("t1"));
        Task t2 = new Task("t2", "Failing Task", () -> {
            throw new RuntimeException("Simulated task failure");
        });
        Task t3 = new Task("t3", "Dependent Task", () -> executed.add("t3"));

        wf.addTask(t1).addTask(t2).addTask(t3);
        wf.addDependency("t1", "t2");
        wf.addDependency("t2", "t3");

        WorkflowExecutionEngine engine = new WorkflowExecutionEngine(true);
        WorkflowExecutionResult result = engine.execute(wf);

        assertFalse(result.isSuccessful());
        assertEquals("t2", result.getFailedTaskId());
        assertEquals("Simulated task failure", result.getFailureReason());

        assertEquals(TaskStatus.SUCCESS, wf.getTask("t1").getStatus());
        assertEquals(TaskStatus.FAILED, wf.getTask("t2").getStatus());
        // Downstream task t3 should NOT have executed and should be marked SKIPPED
        assertEquals(TaskStatus.SKIPPED, wf.getTask("t3").getStatus());
        assertFalse(executed.contains("t3"));
    }

    @Test
    public void testListenerLifecycleCallbacks() {
        Workflow wf = new Workflow("wf-listener", "Listener Test");
        Task t1 = new Task("t1", "Task 1", () -> { });
        wf.addTask(t1);

        List<String> events = new ArrayList<>();
        WorkflowExecutionEngine engine = new WorkflowExecutionEngine();
        engine.addListener(new TaskExecutionListener() {
            @Override
            public void onTaskStarted(Task task) {
                events.add("STARTED:" + task.getId());
            }

            @Override
            public void onTaskCompleted(Task task) {
                events.add("COMPLETED:" + task.getId());
            }

            @Override
            public void onTaskFailed(Task task, String errorMessage) {
                events.add("FAILED:" + task.getId());
            }
        });

        engine.execute(wf);
        assertEquals(List.of("STARTED:t1", "COMPLETED:t1"), events);
    }

    @Test public void independentTasksRunInParallelAndFailedBranchDoesNotBlockIndependentBranch() {
        Workflow workflow=new Workflow("wf-parallel","Parallel branches");
        CountDownLatch starts=new CountDownLatch(2);
        Task failed=new Task("a-fail","Failure",()->{ awaitPeers(starts); throw new RuntimeException("branch failed"); });
        Task independent=new Task("b-independent","Independent",()->awaitPeers(starts));
        Task downstream=new Task("c-downstream","Downstream",()->{});
        Task blocked=new Task("z-blocked","Blocked",()->fail("failed prerequisite branch ran"));
        workflow.addTask(failed).addTask(independent).addTask(downstream).addTask(blocked);
        workflow.addDependency("b-independent","c-downstream");
        workflow.addDependency("a-fail","z-blocked");
        WorkflowExecutionResult result=new WorkflowExecutionEngine(false,2).execute(workflow);
        assertFalse(result.isSuccessful());
        assertEquals(TaskStatus.FAILED,workflow.getTask("a-fail").getStatus());
        assertEquals(TaskStatus.SUCCESS,workflow.getTask("b-independent").getStatus());
        assertEquals(TaskStatus.SUCCESS,workflow.getTask("c-downstream").getStatus());
        assertEquals(TaskStatus.SKIPPED,workflow.getTask("z-blocked").getStatus());
    }

    private static void awaitPeers(CountDownLatch starts) {
        starts.countDown();
        try { if(!starts.await(2,TimeUnit.SECONDS)) throw new IllegalStateException("Independent tasks did not start concurrently"); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException(e); }
    }

    @Test(expected = CircularDependencyException.class)
    public void testEngineRejectsCyclicWorkflow() {
        Workflow wf = new Workflow("wf-cyclic", "Cyclic Workflow");
        wf.addTask(new Task("A", "Task A"));
        wf.addTask(new Task("B", "Task B"));
        wf.addDependency("A", "B");
        wf.addDependency("B", "A");

        WorkflowExecutionEngine engine = new WorkflowExecutionEngine();
        engine.execute(wf);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testEngineRejectsNullWorkflow() {
        WorkflowExecutionEngine engine = new WorkflowExecutionEngine();
        engine.execute(null);
    }
}
