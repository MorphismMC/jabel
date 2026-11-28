package com.example;

/**
 * Java 14 syntax examples lowered to Java 8: switch expressions, arrow rules,
 * multiple case labels, and {@code yield}.
 */
public class Java14FeaturesExample {

    public enum Day { MON, TUE, WED, THU, FRI, SAT, SUN }

    public static class Builder {
        public int n;

        public Builder build(Object o) {
            n++;
            return this;
        }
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

    public String chained(String str) {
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
}
