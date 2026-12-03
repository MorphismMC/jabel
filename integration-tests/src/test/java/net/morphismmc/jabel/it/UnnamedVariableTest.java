package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class UnnamedVariableTest {

    @Test
    void unnamedVariablesAndPatternsWorkInAllPositions() throws Exception {
        assertEquals(42, UnnamedVariableFixture.extractKeep(new UnnamedVariableFixture.Box(42, "ignored")));
        assertEquals(-1, UnnamedVariableFixture.extractKeep("other"));

        // 2 (for-each) + 1 + 10 (basic for) + 10 (TWR) + 12 (lambda) + 5/8 (switch) = 40 / 43
        assertEquals(
                40,
                UnnamedVariableFixture.sumAllUnnamed(
                        Arrays.asList("a", "b"), new UnnamedVariableFixture.Single(1)));
        assertEquals(
                43,
                UnnamedVariableFixture.sumAllUnnamed(
                        Arrays.asList("a", "b"), new UnnamedVariableFixture.Pair(1, 2)));
    }
}
