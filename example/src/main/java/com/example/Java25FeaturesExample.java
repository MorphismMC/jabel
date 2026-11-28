package com.example;

/// Java 25 syntax examples lowered to Java 8: Markdown Javadoc (JEP 467),
/// private members in {@code permits} clauses, flexible constructor bodies (JEP 513),
/// primitive type patterns (JEP 507), and flexible {@code main} entry points (JEP 512).
public class Java25FeaturesExample {

    public sealed static class SealedParent permits SealedParent.PrivatePermit {
        private static final class PrivatePermit extends SealedParent {}

        public static SealedParent create() {
            return new PrivatePermit();
        }
    }

    public static class Base {
        public final int baseValue;

        public Base(int baseValue) {
            this.baseValue = baseValue;
        }
    }

    public static class Child extends Base {
        public final int childTag;
        public final boolean valid;

        public Child(int raw) {
            if (raw < 0) {
                throw new IllegalArgumentException("raw must be >= 0");
            }
            int normalized = raw + 5;
            this.childTag = normalized * 2;
            this.valid = normalized > 10;
            super(normalized);
        }

        public Child(String text) {
            int parsed;
            boolean ok = true;
            try {
                parsed = Integer.parseInt(text);
            } catch (NumberFormatException e) {
                parsed = 0;
                ok = false;
            }
            if (!ok) {
                this.childTag = -1;
            } else {
                this.childTag = parsed * 10;
            }
            this.valid = ok;
            super(parsed);
        }

        public Child(int offset, boolean useDelegation) {
            if (!useDelegation) {
                throw new IllegalStateException("delegation required");
            }
            int adjusted = offset + 2;
            this(adjusted);
        }
    }

    public static class ComplexPrologue extends Base {
        public ComplexPrologue(int n) {
            if (n < 0) {
                throw new IllegalArgumentException("n < 0");
            }
            int sum = 0;
            for (int i = 0; i < n; i++) {
                if (i % 2 == 0) {
                    sum += i;
                }
            }
            super(sum > 100 ? 100 : sum);
        }
    }

    public static class ManyLocals extends Base {
        public final String label;
        public final double ratio;

        public ManyLocals(int a, int b) {
            String lbl = a + "/" + b;
            double r = b != 0 ? (double) a / b : 0.0;
            int sum = a + b;
            super(sum);
            this.label = lbl;
            this.ratio = r;
        }
    }

    public static class SpoofChild extends Base {
        public boolean spoofed;

        public SpoofChild(int value) {
            super(value);
        }

        public SpoofChild(Object[] args) {
            boolean s = false;
            if (args.length > 0) {
                s = true;
            }
            this(0);
            this.spoofed = s;
        }

        public SpoofChild(Object[] args, Void v) {
            this((int) (Integer) args[0]);
            this.spoofed = true;
        }

        public SpoofChild(String s) {
            int parsed = Integer.parseInt(s);
            super(parsed);
        }
    }

    public static class OuterOwner {
        public final int prefix = 100;

        public class InnerChild extends Base {
            public final int combined;

            public InnerChild(int x) {
                if (x <= 0) {
                    throw new IllegalArgumentException("x must be > 0");
                }
                int scaled = x * 3;
                this.combined = scaled + 1;
                super(scaled);
            }
        }
    }

    public record FlexibleRecord(int x, int y) {
        public FlexibleRecord(String text) {
            int len = text == null ? 0 : text.trim().length();
            if (len == 0) {
                throw new IllegalArgumentException("empty");
            }
            this(len, len * 10);
        }
    }

    public static int runLocalAndAnonymous(int seed) {
        class LocalChild extends Base {
            final int tag;

            LocalChild(int v) {
                int next = v + 4;
                this.tag = next * 2;
                super(next);
            }
        }
        Base anon = new Base(seed + 1) {};
        LocalChild local = new LocalChild(seed);
        return local.tag + local.baseValue + anon.baseValue;
    }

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

    public static class InstanceMainEntry {
        public static String last = "";

        void main() {
            last = "instance-main";
        }
    }

    public static class StaticNoArgMainEntry {
        public static String last = "";

        static void main() {
            last = "static-no-arg";
        }
    }

    public static class PackagePrivateMainArgsEntry {
        public static String last = "";

        static void main(String[] args) {
            last = "pkg-args:" + args.length;
        }
    }
}
