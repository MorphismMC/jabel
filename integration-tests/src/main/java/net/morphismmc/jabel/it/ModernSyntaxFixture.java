package net.morphismmc.jabel.it;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.BiFunction;

/**
 * {@code modern-syntax} integration fixture (Java 9-16 frontend-only unlocks lowered to Java 8):
 * {@code @SafeVarargs} on private methods, diamond anonymous classes, effectively final
 * try-with-resources, {@code var} (locals and lambda parameters), switch expressions, text blocks,
 * pattern matching {@code instanceof}, local enums/interfaces, static inner members, nest-mate
 * private access, and {@code strictfp}.
 */
public class ModernSyntaxFixture {

    public enum Day { MON, TUE, WED, THU, FRI, SAT, SUN }

    public static class Builder {
        public int n;

        public Builder build(Object o) {
            n++;
            return this;
        }
    }

    public final List<String> upperList = new ArrayList<>() {
        @Override
        public boolean add(String s) {
            return super.add(s.toUpperCase());
        }
    };

    public final BiFunction<String, String, String> concat = (var a, var b) -> a + b;

    public final BiFunction<Integer, Integer, Integer> add = (var x, var y) -> x + y;

    public final String basicTextBlock = """
            Hello
            World
            """;

    public final String jsonTextBlock = """
            {"name": "test", "value": 42}
            """;

    public final String trailingSpaceTextBlock = """
            Line with space \s
            Next line
            """;

    public final String lineContinuationTextBlock = """
            Single \
            line""";

    public final String formattedTextBlock = String.format("""
            Name: %s
            Age: %d
            """, "Alice", 25);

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

    public boolean[] effectivelyFinalTryWithResources() throws IOException {
        final boolean[] closed = {false};
        Closeable resource = () -> closed[0] = true;
        boolean inside;
        try (resource) {
            inside = !closed[0];
        }
        return new boolean[]{inside, closed[0]};
    }

    public String varExamples() {
        var str = "hello";
        var num = 42;
        var list = new ArrayList<String>();
        var map = new HashMap<String, Integer>();

        list.add(str);
        map.put("key", num);

        for (var i = 0; i < 3; i++) {
            list.add("item" + i);
        }
        var totalLen = 0;
        for (var item : list) {
            totalLen += item.length();
        }
        return list.size() + ":" + map.get("key") + ":" + totalLen;
    }

    public String switchMultipleLabels(Day day) {
        return switch (day) {
            case SAT, SUN -> "weekend";
            case MON, TUE, WED, THU, FRI -> "weekday";
        };
    }

    public String switchRule(Day day) {
        return (switch (day) {
            case MON -> "monday";
            case TUE -> "tuesday";
            default -> "other";
        }).toLowerCase();
    }

    public int switchExpressionWithYield(Day day) {
        return switch (day) {
            case MON -> 1;
            case TUE -> 2;
            default -> {
                int result = day.ordinal();
                yield result;
            }
        };
    }

    public String statementSwitchWithArrow(Day day) {
        String label = "Weekday";
        switch (day) {
            case SAT -> label = "Saturday";
            case SUN -> label = "Sunday";
        }
        return label;
    }

    public String noDefaultInjectedCase(int a) {
        switch (a) {
            case 1 -> {
                return "Wrong value!!";
            }
        }
        return "Passed!";
    }

    public int[] asArrayElements(int a, int b) {
        return new int[]{
                switch (a) { case 1 -> 10; default -> 0; },
                switch (b) { case 2 -> 20; default -> 0; }
        };
    }

    public String chainedSwitch(String str) {
        return switch (
                switch (str) {
                    case "test": {
                        str = "";
                        yield "A";
                    }
                    default: yield "B";
                }
        ) {
            case "A" -> str.isEmpty() ? "got-A" : "err";
            default -> "got-B";
        };
    }

    public int asMethodArgument(int n) {
        return new Builder().build(1).build(switch (n) {
            case 1 -> 10;
            case 2 -> 20;
            default -> n * n;
        }).build(4).n;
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

    public strictfp double strictMethod(double a, double b) {
        return a * b + a / b;
    }

    private String outerSecret() {
        return "outer-secret";
    }

    public class Inner {
        public static class StaticNested {
            public static String tag() {
                return "nested-static";
            }
        }

        public static int staticMethodInsideInner() {
            enum LocalEnum { A, B }
            return LocalEnum.values().length;
        }

        public String accessOuterPrivate() {
            return outerSecret();
        }
    }
}
