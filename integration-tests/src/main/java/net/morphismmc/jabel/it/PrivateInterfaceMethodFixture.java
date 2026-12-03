package net.morphismmc.jabel.it;

import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;

/**
 * {@code private-interface-methods} integration fixture (Java 9): private instance, overloaded, and
 * static interface methods, method references to private helpers, sub-interface private-method
 * isolation, and pattern switches inside interface methods.
 */
public class PrivateInterfaceMethodFixture {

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
