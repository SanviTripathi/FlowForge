package com.flowforge.model;

import com.flowforge.dag.CircularDependencyException;
import com.flowforge.dag.DirectedAcyclicGraph;
import com.flowforge.dag.InvalidWorkflowException;

import java.util.*;

/**
 * Represents a workflow comprising named tasks and directed dependency relationships.
 */
public class Workflow {
    private final String id;
    private final String name;
    private String description;
    private final Map<String, Task> tasks;
    private final DirectedAcyclicGraph dag;

    public Workflow(String id, String name) {
        this(id, name, "");
    }

    public Workflow(String id, String name, String description) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Workflow ID cannot be null or blank.");
        }
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Workflow name cannot be null or blank.");
        }
        this.id = id.trim();
        this.name = name.trim();
        this.description = description == null ? "" : description.trim();
        this.tasks = new LinkedHashMap<>();
        this.dag = new DirectedAcyclicGraph();
    }

    /**
     * Adds a task to the workflow.
     *
     * @param task task to add
     * @throws InvalidWorkflowException if a task with the same ID already exists
     */
    public Workflow addTask(Task task) {
        if (task == null) {
            throw new IllegalArgumentException("Task cannot be null.");
        }
        if (tasks.containsKey(task.getId())) {
            throw new InvalidWorkflowException("Task with ID '" + task.getId() + "' already exists in workflow '" + id + "'.");
        }
        tasks.put(task.getId(), task);
        dag.addNode(task.getId());
        return this;
    }

    /**
     * Declares that downstreamTaskId depends on upstreamTaskId.
     * Upstream task must complete before downstream task can execute.
     *
     * @param upstreamTaskId   prerequisite task ID
     * @param downstreamTaskId dependent task ID
     * @throws InvalidWorkflowException if either task is not found in the workflow
     * @throws CircularDependencyException if this dependency causes a cycle
     */
    public Workflow addDependency(String upstreamTaskId, String downstreamTaskId) {
        if (upstreamTaskId == null || !tasks.containsKey(upstreamTaskId.trim())) {
            throw new InvalidWorkflowException("Upstream task '" + upstreamTaskId + "' does not exist in workflow '" + id + "'.");
        }
        if (downstreamTaskId == null || !tasks.containsKey(downstreamTaskId.trim())) {
            throw new InvalidWorkflowException("Downstream task '" + downstreamTaskId + "' does not exist in workflow '" + id + "'.");
        }

        dag.addEdge(upstreamTaskId.trim(), downstreamTaskId.trim());
        return this;
    }

    /**
     * Validates the workflow structure for cycles and orphaned references.
     *
     * @throws InvalidWorkflowException   if workflow structure is invalid
     * @throws CircularDependencyException if a cycle is detected
     */
    public void validate() {
        if (tasks.isEmpty()) {
            throw new InvalidWorkflowException("Workflow '" + id + "' contains no tasks.");
        }
        // Validating topological sort will detect any cycle
        dag.topologicalSort();
    }

    /**
     * Computes a valid topological execution order for the workflow tasks.
     *
     * @return ordered list of task IDs
     */
    public List<String> getExecutionOrder() {
        return dag.topologicalSort();
    }

    /**
     * Resets all tasks in this workflow to PENDING status.
     */
    public void reset() {
        for (Task task : tasks.values()) {
            task.reset();
        }
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description.trim();
    }

    public Task getTask(String taskId) {
        return taskId != null ? tasks.get(taskId.trim()) : null;
    }

    public Map<String, Task> getTasks() {
        return Collections.unmodifiableMap(tasks);
    }

    public DirectedAcyclicGraph getDag() {
        return dag;
    }

    public int getTaskCount() {
        return tasks.size();
    }

    @Override
    public String toString() {
        return "Workflow{" +
                "id='" + id + '\'' +
                ", name='" + name + '\'' +
                ", taskCount=" + tasks.size() +
                '}';
    }
}
