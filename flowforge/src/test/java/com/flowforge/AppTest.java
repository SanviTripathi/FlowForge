package com.flowforge;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * High-level smoke test for FlowForge App.
 */
public class AppTest {

    @Test
    public void testAppMainRunsWithoutException() {
        // Run main method to ensure all demo scenarios execute cleanly
        App.main(new String[]{});
        assertTrue(true);
    }
}
