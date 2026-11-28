package com.example;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;

/**
 * Java 9 syntax examples lowered to Java 8: {@code @SafeVarargs} on private methods,
 * diamond with anonymous classes, effectively final try-with-resources, and private interface methods.
 */
public class Java9FeaturesExample {

    @SafeVarargs
    private final String joinVarargs(List<String>... lists) {
        StringBuilder sb = new StringBuilder();
        for (List<String> list : lists) {
            sb.append(list.size()).append(':');
        }
        return sb.toString();
    }

    public String invokePrivateSafeVarargs(List<String> a, List<String> b) {
        return joinVarargs(a, b);
    }

    public final List<String> upperList = new ArrayList<>() {
        @Override
        public boolean add(String s) {
            return super.add(s.toUpperCase());
        }
    };

    public boolean[] effectivelyFinalTryWithResources() throws IOException {
        final boolean[] closed = {false};
        Closeable resource = () -> closed[0] = true;
        boolean inside;
        try (resource) {
            inside = !closed[0];
        }
        return new boolean[]{inside, closed[0]};
    }

    public interface WithPrivateMethods {

        private int secretOffset() {
            return 10;
        }

        private int secretOffset(int bonus) {
            return 10 + bonus;
        }

        private static int staticFactor() {
            return 3;
        }

        default int compute(int input) {
            IntUnaryOperator op = x -> (x + secretOffset()) * staticFactor();
            return op.applyAsInt(input);
        }

        default int computeWithMethodRefs(int bonus) {
            IntSupplier instRef = this::secretOffset;
            IntSupplier staticRef = WithPrivateMethods::staticFactor;
            return instRef.getAsInt() + secretOffset(bonus) + staticRef.getAsInt();
        }

        default String patternSwitchInInterface(Object o) {
            return switch (o) {
                case String s when s.length() > 2 -> "long:" + s;
                case String s -> "short:" + s;
                case null, default -> "other";
            };
        }

        static int computeStatic(int input) {
            return input * staticFactor();
        }
    }

    public interface SubPrivateInterface extends WithPrivateMethods {
        private int secretOffset() {
            return 500;
        }

        default int subCompute(int input) {
            return secretOffset() + compute(input);
        }
    }
}
