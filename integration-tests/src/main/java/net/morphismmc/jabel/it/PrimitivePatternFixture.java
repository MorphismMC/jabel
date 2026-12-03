package net.morphismmc.jabel.it;

/// `primitive-patterns` integration fixture (Java 25, JEP 507): primitive types in `instanceof`
/// and `switch` patterns across `boolean`, `byte`, `short`, `char`, `int`, `long`, `float`,
/// `double`, and boxed primitives with `null` and guarded mutations.
public class PrimitivePatternFixture {

    public static String classifyInt(int value) {
        if (value instanceof byte b) {
            return "byte:" + b;
        }
        if (value instanceof short s) {
            return "short:" + s;
        }
        if (value instanceof char c) {
            return "char:" + (int) c;
        }
        return "int:" + value;
    }

    public static String switchBoolean(boolean flag) {
        return switch (flag) {
            case true -> "T";
            case false -> "F";
        };
    }

    public static String switchLong(long value) {
        return switch (value) {
            case 0L -> "zero";
            case 10_000_000_000L -> "ten-billion";
            case int i when i > 0 -> "pos-int:" + i;
            case int i -> "int:" + i;
            case long l -> "long:" + l;
        };
    }

    public static String switchFloat(float value) {
        return switch (value) {
            case -0.0f -> "neg-zero";
            case 0.0f -> "pos-zero";
            case int i -> "int:" + i;
            case float f -> "float:" + f;
        };
    }

    public static String switchDouble(double value) {
        return switch (value) {
            case -0.0d -> "neg-zero";
            case 0.0d -> "pos-zero";
            case int i -> "int:" + i;
            case float f -> "float:" + f;
            case double d -> "double:" + d;
        };
    }

    public static String switchBoxedDouble(Double value) {
        return switch (value) {
            case null -> "null";
            case 2.5d -> "two-half";
            case double v when v instanceof int i -> "int:" + i;
            case double d -> "double:" + d;
        };
    }

    public static String floatSwitchWithNullAndGuardMutation(Float day) {
        return switch (day) {
            case 6f, 7f -> "weekend";
            case null -> "<unknown>";
            case 1f, 2f, 3f, 4f, 5f -> "weekday";
            case Float f when f < 0 -> (day = 10f) + " ";
            default -> "<not a day>";
        };
    }
}
