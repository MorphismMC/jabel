package net.morphismmc.jabel.it;

/**
 * {@code switch-patterns} integration fixture (Java 21): pattern matching {@code switch},
 * {@code case null}, guarded {@code when} clauses, record patterns, nested/generic patterns,
 * sealed exhaustiveness, {@code MatchException} lowering, and enum {@code <clinit>} switch
 * initialization.
 */
public class SwitchPatternFixture {

    public enum InitDeadlockTest {
        START, END;

        public static final String MSG = describe(START);

        public static String describe(InitDeadlockTest dz) {
            return switch (dz) {
                case START -> "starting";
                case END -> "ending";
                case null -> "unknown";
            };
        }
    }

    public enum Grade { LOW, MEDIUM, HIGH }

    public enum Day { MON, TUE, WED, THU, FRI, SAT, SUN }

    public sealed interface Shape permits Circle, Rect {}

    public record Circle(int radius) implements Shape {}

    public record Rect(int w, int h) implements Shape {}

    public sealed interface Geometry permits Point, Triangle, GeoShape {}

    public record Point(int x, int y) implements Geometry {}

    public record Triangle(Point a, Point b, Point c) implements Geometry {}

    public record GeoShape(String name, Triangle triangle) implements Geometry {}

    public record Leaf(int v) {}

    public record Mid(Leaf leaf) {}

    public record Outer(Mid mid) {}

    public sealed interface Result<T> {
        record Ok<T>(T value) implements Result<T> {}
        record Fail<T>(String reason) implements Result<T> {}
    }

    public record Box(int keep, String ignored) {}

    public record FailingRecord(int x) {
        @Override
        public int x() {
            throw new IllegalArgumentException("accessor failed");
        }
    }

    public static class Builder {
        public int n = InitDeadlockTest.START.ordinal();

        public Builder build(Object o) {
            n++;
            return this;
        }
    }

    public static String describe(Object input) {
        return switch (input) {
            case null -> "none";
            case Circle(int r) when r <= 0 -> "invalid-circle";
            case Circle(int r) -> "circle:" + r;
            case Rect(int w, int h) when w == h -> "square:" + w;
            case Rect(int w, int h) -> "rect:" + w + "x" + h;
            case Grade.HIGH -> "top-grade";
            case Grade g -> "grade:" + g.name();
            default -> "unknown:" + input;
        };
    }

    public static int gradeScore(Grade grade) {
        return switch (grade) {
            case null -> 0;
            case LOW -> 1;
            case MEDIUM -> 2;
            case HIGH -> 3;
        };
    }

    public static String enumWithNullAndPattern(Day day) {
        return switch (day) {
            case SAT, Day.SUN -> "weekend";
            case null -> "<unknown>";
            case MON, TUE, WED, THU, FRI -> "weekday";
            case Day d -> "not possible: " + d;
        };
    }

    public static String caseNull(String input) {
        return switch (input) {
            case "hello" -> "hello";
            case null -> "null";
            default -> "other";
        };
    }

    public static String caseNullWithDefault(String input) {
        return switch (input) {
            case "specific" -> "specific";
            case null, default -> "null or default";
        };
    }

    public static String mixedCaseType(Object msg) {
        String v;
        switch (msg) {
            case Day.MON:
                v = "Monday?";
                break;
            case Point(int x, int y) when x > 100:
                v = "Far away at " + x + "," + y;
            case null:
                throw new RuntimeException("null-or-far");
            case String s:
                v = "Message: " + s;
            default:
                v = "Other";
        }
        return v;
    }

    public static String patternSwitchClass(Object obj) {
        return switch (obj) {
            case Class<?> c when c == Integer.class -> "Int";
            case Class<?> c -> "Class: " + c.getName();
            default -> "other";
        };
    }

    public static String patternSwitchWithGuard(Object obj) {
        return (switch (obj) {
            case String s when s.isEmpty() -> "empty";
            case String s when s.length() < 5 -> "short";
            case Integer i -> "int";
            case String s when s.length() > 3 && s.startsWith("a") -> "long-a";
            case String[] s -> "string array:" + s.length;
            case String s -> s;
            case int[] i -> "int array:" + i.length;
            default -> "not a string";
        }).trim();
    }

    public static String nestedSwitch(Object outer, Object inner) {
        return switch (outer) {
            case String s -> switch (inner) {
                case Integer i -> "String+Int: " + s + i;
                default -> switch (inner) {
                    case Float f -> "String+Float: " + s + f;
                    default -> "String+Other";
                };
            };
            case Integer i -> "int";
            default -> "Other";
        };
    }

    public static int inMethod(Object obj) {
        return new Builder().build(1).build(switch (obj) {
            case String s when s.length() > 5 -> s.length() - 5;
            case String s -> s.length();
            case Integer i -> i;
            default -> obj.hashCode();
        }).build(4).n;
    }

    public static boolean switchInIf(Object obj) {
        if (switch (obj) {
            case null -> -1;
            case String s when s.length() > 5 -> s.length() - 5;
            case String s -> s.length();
            case Integer i -> i;
            default -> obj.hashCode();
        } > 0) {
            return true;
        }
        return false;
    }

    public static int recordPatternSwitchStatement(Geometry obj) {
        return switch (obj) {
            case Point(int x, int y) when x == 0 && y == 0: {
                yield 0;
            }
            case Point(int x, int y):
                yield x + y;
            case Triangle(Point p, Point(int bx, int by), Point(int cx, int cy)): {
                int sum = p.x() * p.y();
                sum += bx * by;
                sum += cx * cy;
                yield sum;
            }
            case GeoShape s:
                yield s.name().length();
        };
    }

    public static String deepPattern(Object input, Result<String> result) {
        String resStr = switch (result) {
            case Result.Ok<String>(var v) -> "ok=" + v;
            case Result.Fail<String>(var reason) -> "fail=" + reason;
        };

        String inputStr = switch (input) {
            case Outer(Mid(Leaf(var v))) -> "leaf=" + v;
            case Character ch when ch == 'A' -> "char=A";
            case Character ch -> "char=" + ch;
            case null, default -> "other";
        };

        return "<" + resStr + "|" + inputStr + ">";
    }

    public static int extractKeep(Object o) {
        if (o instanceof Box(int keep, String unused)) {
            return keep;
        }
        return -1;
    }

    public static int unconditionalPattern(String str) {
        if (str instanceof CharSequence cs) {
            return cs.length();
        }
        return -1;
    }

    public static int triggerMatchFailure(Object input) {
        return switch (input) {
            case FailingRecord(int x) -> x;
            default -> -1;
        };
    }
}
