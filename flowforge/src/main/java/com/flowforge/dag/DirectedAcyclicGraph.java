package com.flowforge.dag;

import java.util.*;

/**
 * Directed Acyclic Graph (DAG) for managing workflow tasks and their dependencies.
 * Edges represent dependency order: an edge from A to B means A must complete before B.
 */
public class DirectedAcyclicGraph {
    private final Set<String> nodes;
    private final Map<String, Set<String>> outgoingEdges; // from -> Set<to> (dependents)
    private final Map<String, Set<String>> incomingEdges; // to -> Set<from> (prerequisites)

    public DirectedAcyclicGraph() {
        this.nodes = new LinkedHashSet<>();
        this.outgoingEdges = new HashMap<>();
        this.incomingEdges = new HashMap<>();
    }

    /**
     * Adds a node to the graph if it does not already exist.
     *
     * @param nodeId the node identifier (cannot be null or blank)
     */
    public void addNode(String nodeId) {
        if (nodeId == null || nodeId.trim().isEmpty()) {
            throw new IllegalArgumentException("Node ID cannot be null or blank.");
        }
        String id = nodeId.trim();
        nodes.add(id);
        outgoingEdges.putIfAbsent(id, new LinkedHashSet<>());
        incomingEdges.putIfAbsent(id, new LinkedHashSet<>());
    }

    /**
     * Adds a directed dependency edge from 'from' to 'to'.
     * 'from' represents the upstream prerequisite task.
     * 'to' represents the downstream dependent task.
     *
     * @param from prerequisite task ID
     * @param to   dependent task ID
     * @throws CircularDependencyException if 'from' equals 'to' (self-dependency)
     */
    public void addEdge(String from, String to) {
        if (from == null || from.trim().isEmpty()) {
            throw new IllegalArgumentException("Upstream 'from' node ID cannot be null or blank.");
        }
        if (to == null || to.trim().isEmpty()) {
            throw new IllegalArgumentException("Downstream 'to' node ID cannot be null or blank.");
        }

        String fromId = from.trim();
        String toId = to.trim();

        if (fromId.equals(toId)) {
            throw new CircularDependencyException(Arrays.asList(fromId, toId));
        }

        addNode(fromId);
        addNode(toId);

        outgoingEdges.get(fromId).add(toId);
        incomingEdges.get(toId).add(fromId);
    }

    /**
     * Checks if a node exists in the graph.
     */
    public boolean containsNode(String nodeId) {
        return nodeId != null && nodes.contains(nodeId.trim());
    }

    /**
     * Checks if a directed edge exists from 'from' to 'to'.
     */
    public boolean containsEdge(String from, String to) {
        if (from == null || to == null) return false;
        Set<String> dependents = outgoingEdges.get(from.trim());
        return dependents != null && dependents.contains(to.trim());
    }

    /**
     * Returns all nodes currently registered in the graph.
     */
    public Set<String> getNodes() {
        return Collections.unmodifiableSet(nodes);
    }

    /**
     * Returns all downstream dependent tasks that require the given task to finish first.
     */
    public Set<String> getDependents(String nodeId) {
        if (nodeId == null) return Collections.emptySet();
        Set<String> deps = outgoingEdges.get(nodeId.trim());
        return deps != null ? Collections.unmodifiableSet(deps) : Collections.emptySet();
    }

    /**
     * Returns all upstream prerequisite tasks that must finish before the given task can run.
     */
    public Set<String> getDependencies(String nodeId) {
        if (nodeId == null) return Collections.emptySet();
        Set<String> prereqs = incomingEdges.get(nodeId.trim());
        return prereqs != null ? Collections.unmodifiableSet(prereqs) : Collections.emptySet();
    }

    /**
     * Returns the in-degree of a node (number of upstream prerequisites).
     */
    public int getInDegree(String nodeId) {
        if (nodeId == null) return 0;
        Set<String> prereqs = incomingEdges.get(nodeId.trim());
        return prereqs != null ? prereqs.size() : 0;
    }

    /**
     * Returns true if the graph contains any cycle.
     */
    public boolean hasCycle() {
        return findCycle() != null;
    }

    /**
     * Finds and returns a cycle path in the graph if one exists.
     * Uses Depth-First Search with 3-color state tracking (UNVISITED, VISITING, VISITED).
     *
     * @return a List containing the nodes in the cycle (e.g. [A, B, C, A]), or null if acyclic.
     */
    public List<String> findCycle() {
        // State tracking: 0 = UNVISITED, 1 = VISITING (in current recursion path), 2 = VISITED
        Map<String, Integer> state = new HashMap<>();
        for (String node : nodes) {
            state.put(node, 0);
        }

        List<String> pathStack = new ArrayList<>();

        for (String node : nodes) {
            if (state.get(node) == 0) {
                List<String> cycle = dfsCycleDetection(node, state, pathStack);
                if (cycle != null) {
                    return cycle;
                }
            }
        }

        return null;
    }

    private List<String> dfsCycleDetection(String current, Map<String, Integer> state, List<String> pathStack) {
        state.put(current, 1);
        pathStack.add(current);

        Set<String> neighbors = outgoingEdges.getOrDefault(current, Collections.emptySet());
        for (String neighbor : neighbors) {
            int neighborState = state.getOrDefault(neighbor, 0);

            if (neighborState == 1) {
                // Cycle detected! Extract cycle path from neighbor to current and back to neighbor
                int cycleStartIndex = pathStack.indexOf(neighbor);
                List<String> cycle = new ArrayList<>(pathStack.subList(cycleStartIndex, pathStack.size()));
                cycle.add(neighbor);
                return cycle;
            }

            if (neighborState == 0) {
                List<String> cycle = dfsCycleDetection(neighbor, state, pathStack);
                if (cycle != null) {
                    return cycle;
                }
            }
        }

        pathStack.remove(pathStack.size() - 1);
        state.put(current, 2);
        return null;
    }

    /**
     * Determines a valid topological execution order using Kahn's algorithm (BFS).
     * If ties exist between independent tasks, they are ordered deterministically by node ID.
     *
     * @return ordered list of task IDs
     * @throws CircularDependencyException if a circular dependency is detected
     */
    public List<String> topologicalSort() {
        Map<String, Integer> inDegrees = new HashMap<>();
        for (String node : nodes) {
            inDegrees.put(node, incomingEdges.getOrDefault(node, Collections.emptySet()).size());
        }

        // PriorityQueue ensures deterministic ordering for tasks at the same dependency depth
        PriorityQueue<String> queue = new PriorityQueue<>();
        for (Map.Entry<String, Integer> entry : inDegrees.entrySet()) {
            if (entry.getValue() == 0) {
                queue.offer(entry.getKey());
            }
        }

        List<String> sortedOrder = new ArrayList<>();

        while (!queue.isEmpty()) {
            String current = queue.poll();
            sortedOrder.add(current);

            for (String neighbor : outgoingEdges.getOrDefault(current, Collections.emptySet())) {
                int updatedInDegree = inDegrees.get(neighbor) - 1;
                inDegrees.put(neighbor, updatedInDegree);
                if (updatedInDegree == 0) {
                    queue.offer(neighbor);
                }
            }
        }

        if (sortedOrder.size() < nodes.size()) {
            List<String> cycle = findCycle();
            if (cycle != null) {
                throw new CircularDependencyException(cycle);
            } else {
                throw new CircularDependencyException("Circular dependency detected among workflow tasks.");
            }
        }

        return sortedOrder;
    }

    /**
     * Clears all nodes and edges from the graph.
     */
    public void clear() {
        nodes.clear();
        outgoingEdges.clear();
        incomingEdges.clear();
    }

    public int getNodeCount() {
        return nodes.size();
    }
}
