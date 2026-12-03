package net.morphismmc.jabel.it;

/// `flexible-constructors` integration fixture (Java 25, JEP 513) with Markdown Javadoc (JEP 467):
/// validation, field initialization, try/catch, loops, inner/local/anonymous classes, and records
/// executing statements before `super(...)` or `this(...)`.
public class FlexibleConstructorFixture {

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
            super(Math.min(sum, 100));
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
            this((Integer) args[0]);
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
}
