package com.flowforge.model;

import org.junit.Test;

import static org.junit.Assert.*;

public class TaskTest {

    @Test
    public void testTaskCreationAndDefaults() {
        Task task = new Task("t1", "Sample Task");
        assertEquals("t1", task.getId());
        assertEquals("Sample Task", task.getName());
        assertEquals(TaskStatus.PENDING, task.getStatus());
        assertNull(task.getErrorMessage());
        assertEquals(0, task.getExecutionTimeMs());
        assertFalse(task.getStatus().isTerminal());
    }

    @Test
    public void taskWithoutHandlerFailsInsteadOfReportingSuccess() {
        Task task = new Task("unconfigured", "No Handler");
        assertFalse(task.execute());
        assertEquals(TaskStatus.FAILED, task.getStatus());
        assertEquals("No executable task handler is configured", task.getErrorMessage());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTaskRejectsNullId() {
        new Task(null, "Name");
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTaskRejectsBlankId() {
        new Task("   ", "Name");
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTaskRejectsNullName() {
        new Task("id", null);
    }

    @Test
    public void testSuccessfulExecution() {
        boolean[] executed = {false};
        Task task = new Task("t1", "Worker", () -> executed[0] = true);

        boolean result = task.execute();
        assertTrue(result);
        assertTrue(executed[0]);
        assertEquals(TaskStatus.SUCCESS, task.getStatus());
        assertTrue(task.getStatus().isTerminal());
        assertNull(task.getErrorMessage());
    }

    @Test
    public void testFailedExecutionCapturesError() {
        Task task = new Task("t-fail", "Failing Task", () -> {
            throw new IllegalStateException("Service unreachable");
        });

        boolean result = task.execute();
        assertFalse(result);
        assertEquals(TaskStatus.FAILED, task.getStatus());
        assertTrue(task.getStatus().isTerminal());
        assertEquals("Service unreachable", task.getErrorMessage());
    }

    @Test
    public void testTaskReset() {
        Task task = new Task("t1", "Worker", () -> {
            throw new RuntimeException("Crash");
        });
        task.execute();
        assertEquals(TaskStatus.FAILED, task.getStatus());

        task.reset();
        assertEquals(TaskStatus.PENDING, task.getStatus());
        assertNull(task.getErrorMessage());
        assertEquals(0, task.getExecutionTimeMs());
    }
}
