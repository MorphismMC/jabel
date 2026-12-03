package net.morphismmc.jabel.it;

/**
 * {@code sealed} integration fixture (Java 17 &amp; Java 25): {@code sealed}, {@code final}, and
 * {@code non-sealed} hierarchies, plus private nested classes in {@code permits} clauses.
 */
public class SealedFixture {

    public sealed class Shape permits Circle, Square, Rectangle {
        private final String name;

        public Shape(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    public final class Circle extends Shape {
        public Circle() {
            super("Circle");
        }

        public String test() {
            return Square.label();
        }
    }

    public final class Square extends Shape {
        public Square() {
            super("Square");
        }

        public static String label() {
            return "Square";
        }
    }

    public non-sealed class Rectangle extends Shape {
        public Rectangle() {
            super("Rectangle");
        }
    }

    public class SpecialRectangle extends Rectangle {}

    public sealed static class SealedParent permits SealedParent.PrivatePermit {
        private static final class PrivatePermit extends SealedParent {}

        public static SealedParent create() {
            return new PrivatePermit();
        }
    }
}
