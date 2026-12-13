package com.flowforge.dag;

import org.junit.Test;

import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class DirectedAcyclicGraphTest {

    @Test
    public void testLinearTopologicalSort() {
        DirectedAcyclicGraph dag = new DirectedAcyclicGraph();
        dag.addEdge("A", "B");
        dag.addEdge("B", "C");

        List<String> order = dag.topologicalSort();
        assertEquals(3, order.size());
        assertEquals("A", order.get(0));
        assertEquals("B", order.get(1));
        assertEquals("C", order.get(2));
        assertFalse(dag.hasCycle());
    }

    @Test
    public void testDiamondGraphTopologicalSort() {
        DirectedAcyclicGraph dag = new DirectedAcyclicGraph();
        // Diamond: A -> B, A -> C, B -> D, C -> D
        dag.addEdge("A", "B");
        dag.addEdge("A", "C");
        dag.addEdge("B", "D");
        dag.addEdge("C", "D");

        List<String> order = dag.topologicalSort();
        assertEquals(4, order.size());
        assertEquals("A", order.get(0));
        assertEquals("D", order.get(3));
        // B and C can be in any order between A and D, but both must come before D
        assertTrue(order.indexOf("B") < order.indexOf("D"));
        assertTrue(order.indexOf("C") < order.indexOf("D"));
        assertTrue(order.indexOf("A") < order.indexOf("B"));
        assertTrue(order.indexOf("A") < order.indexOf("C"));
    }

    @Test
    public void testDisconnectedNodes() {
        DirectedAcyclicGraph dag = new DirectedAcyclicGraph();
        dag.addNode("Z");
        dag.addEdge("A", "B");

        List<String> order = dag.topologicalSort();
        assertEquals(3, order.size());
        assertTrue(order.contains("Z"));
        assertTrue(order.indexOf("A") < order.indexOf("B"));
    }

    @Test(expected = CircularDependencyException.class)
    public void testSelfDependencyThrowsException() {
        DirectedAcyclicGraph dag = new DirectedAcyclicGraph();
        dag.addEdge("A", "A");
    }

    @Test
    public void testTwoNodeCycleDetected() {
        DirectedAcyclicGraph dag = new DirectedAcyclicGraph();
        dag.addEdge("A", "B");
        dag.addEdge("B", "A");

        assertTrue(dag.hasCycle());
        try {
            dag.topologicalSort();
            fail("Expected CircularDependencyException");
        } catch (CircularDependencyException e) {
            assertNotNull(e.getMessage());
            assertFalse(e.getCyclePath().isEmpty());
        }
    }

    @Test
    public void testThreeNodeCycleDetected() {
        DirectedAcyclicGraph dag = new DirectedAcyclicGraph();
        dag.addEdge("A", "B");
        dag.addEdge("B", "C");
        dag.addEdge("C", "A");

        assertTrue(dag.hasCycle());
        try {
            dag.topologicalSort();
            fail("Expected CircularDependencyException");
        } catch (CircularDependencyException e) {
            assertTrue(e.getMessage().contains("Circular dependency detected"));
            assertEquals(4, e.getCyclePath().size()); // e.g. [A, B, C, A]
        }
    }

    @Test
    public void testDependenciesAndDependentsQuery() {
        DirectedAcyclicGraph dag = new DirectedAcyclicGraph();
        dag.addEdge("A", "B");
        dag.addEdge("A", "C");
        dag.addEdge("B", "D");

        Set<String> dependentsOfA = dag.getDependents("A");
        assertTrue(dependentsOfA.contains("B"));
        assertTrue(dependentsOfA.contains("C"));

        Set<String> prerequisitesOfD = dag.getDependencies("D");
        assertTrue(prerequisitesOfD.contains("B"));
        assertEquals(1, dag.getInDegree("D"));
        assertEquals(0, dag.getInDegree("A"));
    }
}
