package com.example;

/**
 * Java 17 syntax examples lowered to Java 8: {@code sealed} classes/interfaces
 * ({@code permits}, {@code non-sealed}) and redundant {@code strictfp}.
 */
public class Java17FeaturesExample {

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

    public strictfp double strictMethod(double a, double b) {
        return a * b + a / b;
    }
}
