import { Dependency, TaskDefinition, Workflow } from '../types/workflow';
import { validateDag } from './dag';

export interface MutationResult {
  workflow?: Workflow;
  error?: string;
}

export const TASK_ID_REGEX = /^[A-Za-z0-9_-]{1,100}$/;

/** Adds a task cleanly to the workflow. */
export function addTaskToWorkflow(workflow: Workflow, newTask: TaskDefinition): MutationResult {
  const cleanId = newTask.id.trim();
  if (!TASK_ID_REGEX.test(cleanId)) {
    return { error: 'Task ID must contain 1-100 letters, digits, underscores, or hyphens.' };
  }
  if (!newTask.name.trim()) {
    return { error: 'Task name cannot be empty.' };
  }
  if (workflow.tasks.some((t) => t.id === cleanId)) {
    return { error: `Task ID '${cleanId}' already exists in this workflow.` };
  }
  return {
    workflow: {
      ...workflow,
      tasks: [...workflow.tasks, { ...newTask, id: cleanId, name: newTask.name.trim() }],
    },
  };
}

/**
 * Inserts a new task explicitly onto an existing directed edge (sourceId -> targetId):
 * removes (sourceId -> targetId), adds newTask at midpoint, and creates
 * (sourceId -> newTask.id) and (newTask.id -> targetId).
 * Preserves all existing tasks, configs, and unrelated branches.
 */
export function insertTaskOnEdge(
  workflow: Workflow,
  sourceId: string,
  targetId: string,
  newTask: TaskDefinition
): MutationResult {
  const cleanId = newTask.id.trim();
  if (!TASK_ID_REGEX.test(cleanId)) {
    return { error: 'Task ID must contain 1-100 letters, digits, underscores, or hyphens.' };
  }
  if (!newTask.name.trim()) {
    return { error: 'Task name cannot be empty.' };
  }
  if (workflow.tasks.some((t) => t.id === cleanId)) {
    return { error: `Task ID '${cleanId}' already exists in this workflow.` };
  }

  const sourceTask = workflow.tasks.find((t) => t.id === sourceId);
  const targetTask = workflow.tasks.find((t) => t.id === targetId);
  if (!sourceTask || !targetTask) {
    return { error: 'Selected edge references a missing source or target task.' };
  }

  const matchingEdge = workflow.dependencies.find(
    (d) => d.source === sourceId && d.target === targetId
  );
  if (!matchingEdge) {
    return { error: `Dependency '${sourceId} → ${targetId}' no longer exists in this workflow.` };
  }

  const positionedTask: TaskDefinition = {
    ...newTask,
    id: cleanId,
    name: newTask.name.trim(),
    position: {
      x: Math.round((sourceTask.position.x + targetTask.position.x) / 2),
      y: Math.round((sourceTask.position.y + targetTask.position.y) / 2),
    },
  };

  // Preserve all other edges and replace the chosen direct edge with two replacement edges
  const nextDeps: Dependency[] = [];
  for (const dep of workflow.dependencies) {
    if (dep.source === sourceId && dep.target === targetId) continue;
    nextDeps.push(dep);
  }
  nextDeps.push(
    { id: `dep-${sourceId}-${cleanId}`, source: sourceId, target: cleanId },
    { id: `dep-${cleanId}-${targetId}`, source: cleanId, target: targetId }
  );

  const nextTasks = [...workflow.tasks, positionedTask];
  const validation = validateDag(
    nextTasks.map((t) => t.id),
    nextDeps
  );
  if (!validation.isValid) {
    return { error: validation.error || 'Inserting this task would create an invalid graph.' };
  }

  return {
    workflow: {
      ...workflow,
      tasks: nextTasks,
      dependencies: nextDeps,
    },
  };
}

/** Connects sourceId -> targetId and validates against duplicates, self-loops, and cycles. */
export function connectTasks(workflow: Workflow, sourceId: string, targetId: string): MutationResult {
  if (!sourceId || !targetId) {
    return { error: 'Both source and target tasks are required.' };
  }
  if (sourceId === targetId) {
    return { error: 'Self-dependencies are not allowed (a task cannot depend on itself).' };
  }
  if (!workflow.tasks.some((t) => t.id === sourceId) || !workflow.tasks.some((t) => t.id === targetId)) {
    return { error: 'Cannot connect missing task node.' };
  }
  if (workflow.dependencies.some((d) => d.source === sourceId && d.target === targetId)) {
    return { error: `Dependency '${sourceId} → ${targetId}' already exists.` };
  }

  const nextDeps: Dependency[] = [
    ...workflow.dependencies,
    { id: `dep-${sourceId}-${targetId}`, source: sourceId, target: targetId },
  ];

  const validation = validateDag(
    workflow.tasks.map((t) => t.id),
    nextDeps
  );
  if (!validation.isValid) {
    return { error: validation.error || 'Adding this connection creates a circular dependency.' };
  }

  return {
    workflow: {
      ...workflow,
      dependencies: nextDeps,
    },
  };
}

/** Disconnects an explicit edge (sourceId -> targetId). */
export function disconnectEdge(workflow: Workflow, sourceId: string, targetId: string): MutationResult {
  const nextDeps = workflow.dependencies.filter(
    (d) => !(d.source === sourceId && d.target === targetId)
  );
  return {
    workflow: {
      ...workflow,
      dependencies: nextDeps,
    },
  };
}

/**
 * Removes a task from the workflow using an explicit dependency policy:
 * - 'bridge': reconnects each incoming prerequisite directly to each outgoing dependent.
 * - 'disconnect': removes all incoming and outgoing edges connected to the task.
 */
export function removeTaskFromWorkflow(
  workflow: Workflow,
  taskId: string,
  policy: 'bridge' | 'disconnect' = 'disconnect'
): MutationResult {
  if (!workflow.tasks.some((t) => t.id === taskId)) {
    return { error: `Task '${taskId}' not found.` };
  }

  const incomingSources = workflow.dependencies
    .filter((d) => d.target === taskId)
    .map((d) => d.source);
  const outgoingTargets = workflow.dependencies
    .filter((d) => d.source === taskId)
    .map((d) => d.target);

  const remainingTasks = workflow.tasks.filter((t) => t.id !== taskId);
  const nextDeps = workflow.dependencies.filter(
    (d) => d.source !== taskId && d.target !== taskId
  );

  if (policy === 'bridge') {
    for (const src of incomingSources) {
      for (const dst of outgoingTargets) {
        if (src === dst) continue;
        const exists = nextDeps.some((d) => d.source === src && d.target === dst);
        if (!exists) {
          nextDeps.push({ id: `dep-${src}-${dst}`, source: src, target: dst });
        }
      }
    }
  }

  const validation = validateDag(
    remainingTasks.map((t) => t.id),
    nextDeps
  );
  if (!validation.isValid) {
    return { error: validation.error || 'Removing this task created an invalid graph.' };
  }

  return {
    workflow: {
      ...workflow,
      tasks: remainingTasks,
      dependencies: nextDeps,
    },
  };
}

/** Updates a task's properties and safely rewrites dependencies if its task ID changed. */
export function updateTaskInWorkflow(
  workflow: Workflow,
  previousId: string,
  updatedTask: TaskDefinition
): MutationResult {
  const nextId = updatedTask.id.trim();
  if (!TASK_ID_REGEX.test(nextId)) {
    return { error: 'Task ID must contain 1-100 letters, digits, underscores, or hyphens.' };
  }
  if (!updatedTask.name.trim()) {
    return { error: 'Task name cannot be empty.' };
  }
  if (nextId !== previousId && workflow.tasks.some((t) => t.id === nextId)) {
    return { error: `Task ID '${nextId}' already exists in this workflow.` };
  }

  const nextTasks = workflow.tasks.map((t) =>
    t.id === previousId ? { ...updatedTask, id: nextId, name: updatedTask.name.trim() } : t
  );
  const nextDeps =
    nextId === previousId
      ? workflow.dependencies
      : workflow.dependencies.map((d) => {
          const source = d.source === previousId ? nextId : d.source;
          const target = d.target === previousId ? nextId : d.target;
          return { ...d, id: `dep-${source}-${target}`, source, target };
        });

  return {
    workflow: {
      ...workflow,
      tasks: nextTasks,
      dependencies: nextDeps,
    },
  };
}
