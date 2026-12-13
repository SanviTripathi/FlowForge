import { Dependency } from '../types/workflow';

export interface DagValidationResult {
  isValid: boolean;
  hasCycle: boolean;
  cyclePath?: string[];
  cyclicNodes: Set<string>;
  cyclicEdges: Set<string>; // formatted as `${source}->${target}`
  topologicalOrder: string[];
  error?: string;
}

/**
 * Validates a directed graph of workflow tasks, computes topological execution order,
 * and detects any circular dependencies using Kahn's algorithm and 3-color DFS.
 */
export function validateDag(taskIds: string[], dependencies: Dependency[]): DagValidationResult {
  const cyclicNodes = new Set<string>();
  const cyclicEdges = new Set<string>();

  // Check for immediate self-dependencies
  for (const dep of dependencies) {
    if (dep.source === dep.target) {
      cyclicNodes.add(dep.source);
      cyclicEdges.add(`${dep.source}->${dep.target}`);
      return {
        isValid: false,
        hasCycle: true,
        cyclePath: [dep.source, dep.target],
        cyclicNodes,
        cyclicEdges,
        topologicalOrder: [],
        error: `Self-dependency detected: Task '${dep.source}' cannot depend on itself.`,
      };
    }
  }

  // Build adjacency list and in-degrees
  const outgoing = new Map<string, Set<string>>();
  const incoming = new Map<string, Set<string>>();
  const inDegrees = new Map<string, number>();

  for (const id of taskIds) {
    outgoing.set(id, new Set());
    incoming.set(id, new Set());
    inDegrees.set(id, 0);
  }

  for (const dep of dependencies) {
    if (outgoing.has(dep.source) && incoming.has(dep.target)) {
      outgoing.get(dep.source)!.add(dep.target);
      incoming.get(dep.target)!.add(dep.source);
      inDegrees.set(dep.target, (inDegrees.get(dep.target) || 0) + 1);
    }
  }

  // Kahn's Algorithm for Topological Sort
  const queue: string[] = [];
  // Sort taskIds alphabetically for deterministic tie-breaking
  const sortedTaskIds = [...taskIds].sort();
  for (const id of sortedTaskIds) {
    if ((inDegrees.get(id) || 0) === 0) {
      queue.push(id);
    }
  }

  const topologicalOrder: string[] = [];
  const inDegreeCopy = new Map(inDegrees);

  while (queue.length > 0) {
    // Sort queue to guarantee deterministic order
    queue.sort();
    const current = queue.shift()!;
    topologicalOrder.push(current);

    const neighbors = outgoing.get(current) || new Set();
    for (const neighbor of neighbors) {
      const updated = (inDegreeCopy.get(neighbor) || 1) - 1;
      inDegreeCopy.set(neighbor, updated);
      if (updated === 0) {
        queue.push(neighbor);
      }
    }
  }

  // If topological order size is less than total tasks, a cycle exists!
  if (topologicalOrder.length < taskIds.length) {
    // Perform 3-color DFS to extract exact cycle path: 0=unvisited, 1=visiting, 2=visited
    const state = new Map<string, number>();
    for (const id of taskIds) state.set(id, 0);

    const pathStack: string[] = [];

    function dfs(node: string): string[] | null {
      state.set(node, 1);
      pathStack.push(node);

      const neighbors = outgoing.get(node) || new Set();
      for (const neighbor of neighbors) {
        const neighborState = state.get(neighbor) || 0;
        if (neighborState === 1) {
          // Cycle found!
          const cycleStart = pathStack.indexOf(neighbor);
          const cycle = pathStack.slice(cycleStart);
          cycle.push(neighbor);
          return cycle;
        }
        if (neighborState === 0) {
          const result = dfs(neighbor);
          if (result) return result;
        }
      }

      pathStack.pop();
      state.set(node, 2);
      return null;
    }

    let detectedCycle: string[] | null = null;
    for (const id of taskIds) {
      if ((state.get(id) || 0) === 0) {
        detectedCycle = dfs(id);
        if (detectedCycle) break;
      }
    }

    if (detectedCycle) {
      for (const node of detectedCycle) cyclicNodes.add(node);
      for (let i = 0; i < detectedCycle.length - 1; i++) {
        cyclicEdges.add(`${detectedCycle[i]}->${detectedCycle[i + 1]}`);
      }
      return {
        isValid: false,
        hasCycle: true,
        cyclePath: detectedCycle,
        cyclicNodes,
        cyclicEdges,
        topologicalOrder: [],
        error: `Circular dependency detected: ${detectedCycle.join(' -> ')}`,
      };
    }

    return {
      isValid: false,
      hasCycle: true,
      cyclicNodes,
      cyclicEdges,
      topologicalOrder: [],
      error: 'Circular dependency detected among workflow tasks.',
    };
  }

  return {
    isValid: true,
    hasCycle: false,
    cyclicNodes,
    cyclicEdges,
    topologicalOrder,
  };
}

/**
 * Returns all upstream prerequisite task IDs for the given task.
 */
export function getPrerequisites(taskId: string, dependencies: Dependency[]): string[] {
  return dependencies.filter(d => d.target === taskId).map(d => d.source);
}

/**
 * Returns all downstream dependent task IDs that wait for the given task.
 */
export function getDependents(taskId: string, dependencies: Dependency[]): string[] {
  return dependencies.filter(d => d.source === taskId).map(d => d.target);
}
