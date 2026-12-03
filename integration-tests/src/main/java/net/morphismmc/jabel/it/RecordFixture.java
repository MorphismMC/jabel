package net.morphismmc.jabel.it;

import java.util.Objects;

/**
 * {@code records} integration fixture (Java 16): canonical and compact constructors, generics,
 * all-primitive components, array components, custom overrides, and exact JDK
 * {@code equals}/{@code hashCode}/{@code toString} semantics without {@code java.lang.Record}.
 */
public record RecordFixture(int i, String s, long l, float f, double d, String[] arr, boolean b) {

    public static final RecordFixture DUMMY = new RecordFixture(0, null, 0, 0, 0, null, true);

    public RecordFixture {
        if (i > 1_000_000) {
            throw new IllegalArgumentException("'i' is too big");
        }
    }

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
}
