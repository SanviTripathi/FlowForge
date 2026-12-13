package com.flowforge.model;

import com.flowforge.dag.CircularDependencyException;
import com.flowforge.dag.InvalidWorkflowException;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class WorkflowTest {

    @Test
    public void testWorkflowCreationAndAddingTasks() {
        Workflow wf = new Workflow("wf-1", "Test Workflow");
        wf.addTask(new Task("t1", "Task 1"))
          .addTask(new Task("t2", "Task 2"));

        assertEquals("wf-1", wf.getId());
        assertEquals("Test Workflow", wf.getName());
        assertEquals(2, wf.getTaskCount());
        assertNotNull(wf.getTask("t1"));
    }

    @Test(expected = InvalidWorkflowException.class)
    public void testDuplicateTaskIdRejected() {
        Workflow wf = new Workflow("wf-dup", "Duplicate Task Workflow");
        wf.addTask(new Task("t1", "Task 1"));
        wf.addTask(new Task("t1", "Duplicate Task 1"));
    }

    @Test(expected = InvalidWorkflowException.class)
    public void testNonExistentUpstreamTaskRejected() {
        Workflow wf = new Workflow("wf-invalid", "Invalid Workflow");
        wf.addTask(new Task("t1", "Task 1"));
        wf.addDependency("missing-upstream", "t1");
    }

    @Test(expected = InvalidWorkflowException.class)
    public void testNonExistentDownstreamTaskRejected() {
        Workflow wf = new Workflow("wf-invalid", "Invalid Workflow");
        wf.addTask(new Task("t1", "Task 1"));
        wf.addDependency("t1", "missing-downstream");
    }

    @Test(expected = InvalidWorkflowException.class)
    public void testEmptyWorkflowValidationThrows() {
        Workflow wf = new Workflow("wf-empty", "Empty Workflow");
        wf.validate();
    }

    @Test
    public void testWorkflowExecutionOrderCalculation() {
        Workflow wf = new Workflow("wf-order", "Order Workflow");
        wf.addTask(new Task("step1", "First"))
          .addTask(new Task("step2", "Second"))
          .addTask(new Task("step3", "Third"));

        wf.addDependency("step1", "step2");
        wf.addDependency("step2", "step3");

        List<String> order = wf.getExecutionOrder();
        assertEquals(List.of("step1", "step2", "step3"), order);
    }

    @Test(expected = CircularDependencyException.class)
    public void testWorkflowWithCycleFailsValidation() {
        Workflow wf = new Workflow("wf-cycle", "Cyclic Workflow");
        wf.addTask(new Task("t1", "Task 1"))
          .addTask(new Task("t2", "Task 2"));

        wf.addDependency("t1", "t2");
        wf.addDependency("t2", "t1");

        wf.validate();
    }

    @Test
    public void testWorkflowReset() {
        Workflow wf = new Workflow("wf-reset", "Reset Workflow");
        Task task = new Task("t1", "Task 1");
        task.setStatus(TaskStatus.SUCCESS);
        wf.addTask(task);

        wf.reset();
        assertEquals(TaskStatus.PENDING, wf.getTask("t1").getStatus());
    }
}
