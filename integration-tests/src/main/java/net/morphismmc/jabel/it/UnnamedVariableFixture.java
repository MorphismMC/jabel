package net.morphismmc.jabel.it;

import java.util.List;
import java.util.function.BiFunction;

/**
 * {@code unnamed-variables} integration fixture (Java 22, JEP 456): unnamed variables and patterns
 * ({@code _}) in local declarations, {@code catch}, record patterns, loops, try-with-resources,
 * lambda parameters, and {@code switch} cases.
 */
public class UnnamedVariableFixture {

    public record Box(int keep, String ignored) {}

    public sealed interface Item permits Single, Pair {}

    public record Single(int v) implements Item {}

    public record Pair(int a, int b) implements Item {}

    public static int extractKeep(Object o) {
        int _ = 123;
        try {
            if (o instanceof Box(int keep, String _)) {
                return keep;
            }
            throw new IllegalStateException("not a box");
        } catch (IllegalStateException _) {
            return -1;
        }
    }

    public static int sumAllUnnamed(List<String> list, Item item) throws Exception {
        int total = 0;
        for (var _ : list) {
            total += 1;
        }
        for (int i = 0, _ = total++; i < 2; i++) {
            total += 5;
        }
        AutoCloseable res = () -> {};
        try (var _ = res) {
            total += 10;
        }
        BiFunction<String, Integer, Integer> second = (_, v) -> v * 3;
        total += second.apply("unused", 4);

        total += switch (item) {
            case Single _ -> 5;
            case Pair(_, _) -> 8;
        };
        return total;
    }
}
