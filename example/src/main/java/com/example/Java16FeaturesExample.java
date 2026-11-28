package com.example;

import java.util.List;
import java.util.Objects;

/**
 * Java 16 syntax examples lowered to Java 8: pattern matching {@code instanceof},
 * reifiable {@code instanceof}, {@code record} classes, and local interfaces / enums.
 */
public class Java16FeaturesExample {

    public interface Summarizable {
        String summary();
    }

    public record Pair<A, B>(A first, B second) {}

    public record Point(int x, int y) {
        public Point(int x, int y) {
            if (x > Short.MAX_VALUE) {
                throw new IllegalArgumentException("x too large");
            }
            this.x = x;
            if (y > Short.MAX_VALUE) {
                throw new IllegalArgumentException("y too large");
            }
            this.y = y;
        }
    }

    public record Person(String name, int age) {
        public static final String PLANET = "Earth";

        public Person {
            Objects.requireNonNull(name);
            if (age < 0) {
                throw new IllegalArgumentException("negative age");
            }
        }
    }

    public record AllPrimitives(
            byte b, short s, char c, int i, long l, float f, double d, boolean flag
    ) implements Summarizable {
        @Override
        public String summary() {
            return b + ":" + s + ":" + c + ":" + i + ":" + l + ":" + f + ":" + d + ":" + flag;
        }
    }

    public record CustomToStringRecord(int code, String name) {
        @Override
        public String toString() {
            return name + "#" + code;
        }
    }

    public record MultipleTypes(
            boolean bool, byte b, short s, int i, long l, float f, double d, String str, Point p
    ) {
        @Override
        public boolean equals(Object o) {
            return this == o;
        }

        @Override
        public String str() {
            return "different string: " + str;
        }
    }

    public static int patternMatchingInstanceof(Object obj) {
        if (obj instanceof String s && s.length() > 3) {
            return s.length() * 10;
        }
        return obj instanceof String s ? s.length() : -1;
    }

    public static int inlinePatternMatching(Object obj) {
        return obj instanceof String s ? s.length() : obj instanceof Integer i ? i : -1;
    }

    public static int reifiableTypesInstanceof(Object obj) {
        if (!(obj instanceof List<?> list)) {
            return -1;
        }
        return list.size();
    }

    public static String localInterfaceAndEnum(String input) {
        interface LocalFmt {
            String format(String s);
        }
        enum Tag { OK }
        LocalFmt fmt = s -> "<" + Tag.OK + ":" + s + ">";
        return fmt.format(input);
    }
}
