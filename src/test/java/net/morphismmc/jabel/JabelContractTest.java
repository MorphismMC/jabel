package net.morphismmc.jabel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.tools.Diagnostic;
import net.morphismmc.jabel.config.JabelConfig;
import net.morphismmc.jabel.log.LogLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class JabelContractTest {

    @Test
    void java9To16FrontendAndPrivateInterfaceMethods() throws Exception {
        String source = """
            package p;
            import java.util.*;
            import java.util.concurrent.Callable;
            import java.util.function.IntSupplier;

            public class ModernFeatures {
                public interface Greeter {
                    private String prefix() {
                        return "hi:";
                    }
                    private static String suffix() {
                        return "!";
                    }
                    default String greet(String name) {
                        IntSupplier len = () -> prefix().length();
                        return prefix() + name + suffix() + len.getAsInt();
                    }
                    static String staticGreet(String name) {
                        return name + suffix();
                    }
                }

                @SafeVarargs
                private static int sumSizes(List<String>... lists) {
                    var total = 0;
                    for (var l : lists) {
                        total += l.size();
                    }
                    return total;
                }

                public static String run() throws Exception {
                    var g = new Greeter() {};
                    var block = \"\"\"
                            line1
                            line2\"\"\";
                    var sw = switch (block.length()) {
                        case 1, 2 -> "short";
                        case 11 -> {
                            yield "exact";
                        }
                        default -> "other";
                    };

                    Callable<String> anon = new Callable<>() {
                        @Override
                        public String call() {
                            return "anon";
                        }
                    };

                    final int[] closed = {0};
                    AutoCloseable res = () -> closed[0] = 1;
                    try (res) {
                        Object obj = sw;
                        if (obj instanceof String s) {
                            enum LocalKind { OK }
                            return g.greet(s) + "|" + Greeter.staticGreet(anon.call())
                                    + "|" + sumSizes(Collections.singletonList(LocalKind.OK.name()))
                                    + "|" + closed[0];
                        }
                    }
                    return "fail";
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.ModernFeatures", source));
        Class<?> cls = res.toClassLoader().loadClass("p.ModernFeatures");
        String out = (String) cls.getMethod("run").invoke(null);
        assertEquals("hi:exact!3|anon!|1|0", out);
    }

    @Test
    void recordsLoweredWithExactObjectMethodsSemantics() throws Exception {
        String source = """
            package p;

            public class RecordSuite {
                public record Empty() {}
                public record Box<T>(T value) {}
                public record Sample(int i, String s, long l, float f, double d, char[] chars, boolean b) {
                    public Sample {
                        if (i < 0) throw new IllegalArgumentException("negative");
                    }
                }

                public static boolean testNanAndNegZero() {
                    Sample a = new Sample(1, "x", 2L, Float.NaN, -0.0d, new char[]{'a', 'b'}, true);
                    Sample b = new Sample(1, "x", 2L, Float.NaN, -0.0d, a.chars(), true);
                    Sample c = new Sample(1, "x", 2L, Float.NaN, +0.0d, a.chars(), true);
                    return a.equals(b) && !a.equals(c) && a.hashCode() == b.hashCode();
                }

                public static String testToString() {
                    record LocalRec(int x, char[] arr) {}
                    LocalRec lr = new LocalRec(7, new char[]{'z'});
                    return new Empty().toString() + "|" + new Box<>("ok").toString()
                            + "|" + lr.toString().replaceAll("@[0-9a-f]+", "@H");
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.RecordSuite", source));
        Class<?> cls = res.toClassLoader().loadClass("p.RecordSuite");
        assertTrue((Boolean) cls.getMethod("testNanAndNegZero").invoke(null));
        String ts = (String) cls.getMethod("testToString").invoke(null);
        assertEquals("Empty[]|Box[value=ok]|LocalRec[x=7, arr=[C@H]", ts);
    }

    @Test
    void recordLubReferencesInNonRecordClassesAreLowered() throws Exception {
        String source = """
            package p;
            import java.util.Arrays;
            import java.util.stream.Stream;

            public class Lub {
                public record A(int x) {}
                public record B(int y) {}

                public static Object asList() {
                    return Arrays.asList(new A(1), new B(2));
                }

                public static String tern(boolean c) {
                    return (c ? new A(1) : new B(2)).toString();
                }

                public static long streamCount() {
                    return Stream.of(new A(1), new B(2)).map(r -> r.toString()).count();
                }

                public static Object varTernary(boolean c) {
                    var r = c ? new A(1) : new B(2);
                    return r;
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Lub", source));
        Class<?> lub = res.toClassLoader().loadClass("p.Lub");
        assertEquals("A[x=1]", lub.getMethod("tern", boolean.class).invoke(null, true));
        assertEquals("B[y=2]", lub.getMethod("tern", boolean.class).invoke(null, false));
        assertEquals(
                List.of("A[x=1]", "B[y=2]"),
                ((List<?>) lub.getMethod("asList").invoke(null))
                        .stream().map(Object::toString).toList());
        assertEquals(2L, lub.getMethod("streamCount").invoke(null));
        assertEquals(
                "B[y=2]",
                lub.getMethod("varTernary", boolean.class).invoke(null, false).toString());
    }

    @Test
    void sealedClassesStrictAndKeepMetadataModes() {
        String source = """
            package p;

            public sealed class Shape permits Shape.Circle, Rect {
                public static final class Circle extends Shape {}
                private static final class Unused {}
            }
            non-sealed class Rect extends Shape {}
            """;

        // Default: strict Java 8 (no PermittedSubclasses attribute)
        InMemoryCompilerHarness.CompilationResult strict =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Shape", source));
        assertFalse(hasPermittedSubclasses(strict.classes().get("p.Shape")));

        // Opt-in: keep-sealed-metadata retains PermittedSubclasses attribute
        InMemoryCompilerHarness.CompilationResult kept =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Shape", source), "keep-sealed-metadata");
        assertTrue(hasPermittedSubclasses(kept.classes().get("p.Shape")));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void switchPatternsRecordPatternsEnumsGuardsAndMatchException() throws Exception {
        String source = """
            package p;

            public class SwitchSuite {
                public enum Color { RED, GREEN, BLUE }
                public sealed interface Expr permits Lit, Pair {}
                public record Lit(int v) implements Expr {}
                public record Pair(Expr left, Expr right) implements Expr {}
                public record ThrowingRec(int x) {
                    @Override
                    public int x() {
                        throw new IllegalArgumentException("boom");
                    }
                }

                public static String classify(Object o) {
                    return switch (o) {
                        case null -> "null";
                        case String s when "hello".equals(s) -> "greeting";
                        case String s -> "str:" + s;
                        case Integer i when i == 42 -> "forty-two";
                        case Integer i when i > 100 -> "big-int:" + i;
                        case Integer i -> "int:" + i;
                        case Color.RED -> "red";
                        case Color c -> "color:" + c.name();
                        case Pair(Lit(var a), Lit(var b)) when a == b -> "same:" + a;
                        case Pair(Lit(var a), Lit(var b)) -> "pair:" + a + "," + b;
                        case Expr e -> "expr:" + e;
                        default -> "other:" + o;
                    };
                }

                public static String stringSwitch(String s) {
                    return switch (s) {
                        case null -> "null-str";
                        case "hello" -> "const-hello";
                        case String str when str.length() > 5 -> "long:" + str;
                        default -> "other-str:" + s;
                    };
                }

                public static String intSwitch(Integer n) {
                    return switch (n) {
                        case null -> "null-int";
                        case 42 -> "const-42";
                        case Integer i when i > 10 -> "gt10:" + i;
                        default -> "other-int:" + n;
                    };
                }

                public static String enumSwitch(Color c) {
                    return switch (c) {
                        case null -> "null-color";
                        case RED -> "r";
                        case Color col when col == Color.GREEN -> "guarded-g";
                        case BLUE -> "b";
                        default -> "fallback";
                    };
                }

                public static int deconstructThrowing(Object o) {
                    return switch (o) {
                        case ThrowingRec(int x) -> x;
                        default -> -1;
                    };
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.SwitchSuite", source));
        ClassLoader cl = res.toClassLoader();
        Class<?> cls = cl.loadClass("p.SwitchSuite");
        Class<?> colorCls = cl.loadClass("p.SwitchSuite$Color");
        Class<?> litCls = cl.loadClass("p.SwitchSuite$Lit");
        Class<?> pairCls = cl.loadClass("p.SwitchSuite$Pair");
        Class<?> throwingCls = cl.loadClass("p.SwitchSuite$ThrowingRec");

        Method classify = cls.getMethod("classify", Object.class);
        assertEquals("null", classify.invoke(null, new Object[] {null}));
        assertEquals("greeting", classify.invoke(null, "hello"));
        assertEquals("forty-two", classify.invoke(null, 42));
        assertEquals("big-int:200", classify.invoke(null, 200));
        assertEquals("int:5", classify.invoke(null, 5));
        assertEquals("red", classify.invoke(null, Enum.valueOf(colorCls.asSubclass(Enum.class), "RED")));
        assertEquals("color:BLUE", classify.invoke(null, Enum.valueOf(colorCls.asSubclass(Enum.class), "BLUE")));

        Method stringSwitch = cls.getMethod("stringSwitch", String.class);
        assertEquals("null-str", stringSwitch.invoke(null, new Object[] {null}));
        assertEquals("const-hello", stringSwitch.invoke(null, "hello"));
        assertEquals("long:abcdef", stringSwitch.invoke(null, "abcdef"));
        assertEquals("other-str:hi", stringSwitch.invoke(null, "hi"));

        Method intSwitch = cls.getMethod("intSwitch", Integer.class);
        assertEquals("null-int", intSwitch.invoke(null, new Object[] {null}));
        assertEquals("const-42", intSwitch.invoke(null, 42));
        assertEquals("gt10:20", intSwitch.invoke(null, 20));
        assertEquals("other-int:3", intSwitch.invoke(null, 3));

        Object lit3a = litCls.getConstructor(int.class).newInstance(3);
        Object lit3b = litCls.getConstructor(int.class).newInstance(3);
        Object lit4 = litCls.getConstructor(int.class).newInstance(4);
        Object pairSame = pairCls.getConstructor(cl.loadClass("p.SwitchSuite$Expr"), cl.loadClass("p.SwitchSuite$Expr"))
                .newInstance(lit3a, lit3b);
        Object pairDiff = pairCls.getConstructor(cl.loadClass("p.SwitchSuite$Expr"), cl.loadClass("p.SwitchSuite$Expr"))
                .newInstance(lit3a, lit4);
        assertEquals("same:3", classify.invoke(null, pairSame));
        assertEquals("pair:3,4", classify.invoke(null, pairDiff));

        Method enumSwitch = cls.getMethod("enumSwitch", colorCls);
        assertEquals("null-color", enumSwitch.invoke(null, new Object[] {null}));
        assertEquals("r", enumSwitch.invoke(null, Enum.valueOf(colorCls.asSubclass(Enum.class), "RED")));
        assertEquals("guarded-g", enumSwitch.invoke(null, Enum.valueOf(colorCls.asSubclass(Enum.class), "GREEN")));
        assertEquals("b", enumSwitch.invoke(null, Enum.valueOf(colorCls.asSubclass(Enum.class), "BLUE")));

        Method deconstructThrowing = cls.getMethod("deconstructThrowing", Object.class);
        Object tr = throwingCls.getConstructor(int.class).newInstance(10);
        InvocationTargetException ite =
                assertThrows(InvocationTargetException.class, () -> deconstructThrowing.invoke(null, tr));
        assertEquals(IllegalStateException.class, ite.getCause().getClass());
        assertEquals(IllegalArgumentException.class, ite.getCause().getCause().getClass());
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void unnamedVariablesJava22() throws Exception {
        String source = """
            package p;
            public class UnnamedSuite {
                public record Pair(int a, int b) {}
                public static int run(Object o) {
                    int _ = 99;
                    try {
                        if (o instanceof Pair(int first, int _)) {
                            return first;
                        }
                        throw new RuntimeException();
                    } catch (RuntimeException _) {
                        return -1;
                    }
                }
            }
            """;
        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.UnnamedSuite", source));
        ClassLoader cl = res.toClassLoader();
        Class<?> cls = cl.loadClass("p.UnnamedSuite");
        Class<?> pairCls = cl.loadClass("p.UnnamedSuite$Pair");
        assertEquals(
                7,
                cls.getMethod("run", Object.class)
                        .invoke(
                                null,
                                pairCls.getConstructor(int.class, int.class).newInstance(7, 8)));
        assertEquals(-1, cls.getMethod("run", Object.class).invoke(null, "nope"));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_25)
    void flexibleConstructorBodiesJava25() throws Exception {
        String source = """
            package p;
            public class FlexCtorSuite {
                public static class Base {
                    public final int doubled;
                    Base(int x) {
                        this.doubled = x * 2;
                    }
                }
                public static class Child extends Base {
                    public final int tag;
                    public Child(int raw) {
                        if (raw <= 0) {
                            throw new IllegalArgumentException("must be positive");
                        }
                        int normalized = raw + 1;
                        this.tag = normalized * 10;
                        super(normalized);
                    }
                }
            }
            """;
        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.FlexCtorSuite", source));
        Class<?> childCls = res.toClassLoader().loadClass("p.FlexCtorSuite$Child");
        Object child = childCls.getConstructor(int.class).newInstance(4);
        assertEquals(50, childCls.getDeclaredField("tag").get(child));
        assertEquals(10, childCls.getSuperclass().getDeclaredField("doubled").get(child));
    }

    @Test
    void enforcesRelease8ApiBoundariesAndByteBufferFlip() {
        InMemoryCompilerHarness.CompilationResult listOfRes = InMemoryCompilerHarness.compile(Map.of(
                "p.BadApi1", "package p; import java.util.List; public class BadApi1 { Object x = List.of(1); }"));
        assertFalse(listOfRes.success(), "List.of must be rejected under --release 8");

        InMemoryCompilerHarness.CompilationResult isBlankRes = InMemoryCompilerHarness.compile(
                Map.of("p.BadApi2", "package p; public class BadApi2 { boolean b = \"x\".isBlank(); }"));
        assertFalse(isBlankRes.success(), "String.isBlank must be rejected under --release 8");

        InMemoryCompilerHarness.CompilationResult bufRes =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.BufUse", """
                    package p;
                    import java.nio.ByteBuffer;
                    public class BufUse {
                        public static Object flipIt(ByteBuffer b) { return b.flip(); }
                    }
                    """));
        List<String> flipReturnTypes = new ArrayList<>();
        new ClassReader(bufRes.classes().get("p.BufUse"))
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String descriptor, String signature, String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int opcode, String owner, String mName, String mDesc, boolean isInterface) {
                                        if ("java/nio/ByteBuffer".equals(owner) && "flip".equals(mName)) {
                                            flipReturnTypes.add(mDesc);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        assertEquals(List.of("()Ljava/nio/Buffer;"), flipReturnTypes);
    }

    @Test
    void rejectsDirectPhantomSymbolReferencesInUserSource() {
        int jdkFeature = Runtime.version().feature();
        List<String> jdk17Sources = List.of(
                "package p; import java.lang.Record; public class B1 {}",
                "package p; public class B2 { Object x(java.lang.Record r) { return r; } }",
                "package p; public class B5 { Object f() throws Throwable { return"
                        + " java.lang.runtime.ObjectMethods.bootstrap(null, \"\", null, B5.class, \"\"); } }");
        for (int i = 0; i < jdk17Sources.size(); i++) {
            String name = "p.B" + (i + 1);
            InMemoryCompilerHarness.CompilationResult res =
                    InMemoryCompilerHarness.compile(Map.of(name, jdk17Sources.get(i)));
            assertFalse(res.success(), "Expected compile failure for phantom reference in " + name);
            assertTrue(
                    res.formattedDiagnostics().contains("Cannot directly reference"),
                    "Expected Jabel phantom guard error for " + name + ", got:\n" + res.formattedDiagnostics());
        }

        List<String> jdk21Sources = List.of(
                "package p; public class B3 { void f() { try {} catch (java.lang.MatchException e) {} } }",
                "package p; public class B4 { Object f() throws Throwable { return"
                        + " java.lang.runtime.SwitchBootstraps.typeSwitch(null, \"\", null); } }");
        for (int i = 0; i < jdk21Sources.size(); i++) {
            String name = "p.B21_" + i;
            InMemoryCompilerHarness.CompilationResult res =
                    InMemoryCompilerHarness.compile(Map.of(name, jdk21Sources.get(i)));
            assertFalse(res.success(), "Expected compile failure for phantom reference in " + name);
            if (jdkFeature >= 21) {
                assertTrue(
                        res.formattedDiagnostics().contains("Cannot directly reference"),
                        "Expected Jabel phantom guard error for " + name + ", got:\n" + res.formattedDiagnostics());
            }
        }
    }

    @Test
    void wildcardImportOfPhantomOnlyPackageIsRejected() {
        InMemoryCompilerHarness.CompilationResult res = InMemoryCompilerHarness.compile(
                Map.of("p.W1", "package p; import java.lang.runtime.*; public class W1 {}"));
        assertFalse(res.success(), "import java.lang.runtime.* must be rejected under --release 8");
        assertTrue(
                res.formattedDiagnostics().contains("Cannot directly reference"),
                "Expected phantom-package import error, got:\n" + res.formattedDiagnostics());

        InMemoryCompilerHarness.CompilationResult res2 = InMemoryCompilerHarness.compile(
                Map.of("p.W2", "package p; import java.lang.constant.*; public class W2 {}"));
        assertFalse(res2.success(), "import java.lang.constant.* must be rejected under --release 8");
        assertTrue(res2.formattedDiagnostics().contains("Cannot directly reference"));

        // java.lang.invoke exists on the real platform path — wildcard import stays legal
        InMemoryCompilerHarness.compileAndAudit(Map.of(
                "p.W3", "package p; import java.lang.invoke.*; public class W3 { java.lang.invoke.MethodType t; }"));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void pluginIsInactiveForNonJava8Targets() {
        InMemoryCompilerHarness.CompilationResult res = InMemoryCompilerHarness.compileWithOptions(
                Map.of("p.Modern", "package p; public class Modern { public String s() { return \"v\" + 21; } }"),
                List.of("--release", "21"));
        assertTrue(res.success(), res.formattedDiagnostics());
        byte[] bytes = res.classes().get("p.Modern");
        int major = ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
        assertEquals(65, major, "classfile major version must not be clamped to v52 when targeting 21");
        assertTrue(
                res.formattedDiagnostics().contains("Jabel is inactive"),
                "expected inactivity warning, got:\n" + res.formattedDiagnostics());
    }

    @Test
    void frameMergesResolvePlatformAndClasspathSupertypes() throws Exception {
        // java.sql.* is loaded by the platform classloader — invisible to the bootstrap loader
        String sqlSource = """
            package p;
            public class SqlMerge {
                public record Trigger(int x) {
                    public static int pick(boolean c) {
                        java.sql.SQLException e =
                                c ? new java.sql.BatchUpdateException() : new java.sql.SQLTimeoutException();
                        return e.getErrorCode();
                    }
                }
            }
            """;
        var sqlRes = InMemoryCompilerHarness.compileAndAudit(Map.of("p.SqlMerge", sqlSource));
        Class<?> trig = sqlRes.toClassLoader().loadClass("p.SqlMerge$Trigger");
        // Without a resolvable common supertype the merged frame is java/lang/Object -> VerifyError
        assertEquals(0, trig.getMethod("pick", boolean.class).invoke(null, true));

        // External -classpath dependency: base/subclasses are absent from this round's AST
        var depRes = InMemoryCompilerHarness.compile(Map.of(
                "dep.Animal", "package dep; public class Animal {}",
                "dep.Dog", "package dep; public class Dog extends Animal {}",
                "dep.Cat", "package dep; public class Cat extends Animal {}"));
        assertTrue(depRes.success(), depRes.formattedDiagnostics());
        Path depDir = Files.createTempDirectory("jabel-dep-classes");
        for (Map.Entry<String, byte[]> entry : depRes.classes().entrySet()) {
            Path file = depDir.resolve(entry.getKey().replace('.', '/') + ".class");
            Files.createDirectories(file.getParent());
            Files.write(file, entry.getValue());
        }
        String caller = """
            package p;
            public class DepMerge {
                public record Trigger(int x) {
                    public static String pick(boolean c) {
                        dep.Animal a = c ? new dep.Dog() : new dep.Cat();
                        return a.getClass().getSimpleName();
                    }
                }
            }
            """;
        var callerRes = InMemoryCompilerHarness.compileWithOptions(
                Map.of("p.DepMerge", caller), List.of("-classpath", depDir.toString()));
        assertTrue(callerRes.success(), callerRes.formattedDiagnostics());
        BytecodeAuditor.auditJava8Strict(
                "p.DepMerge$Trigger", callerRes.classes().get("p.DepMerge$Trigger"), false);
        List<String> mergedLocals = new ArrayList<>();
        new ClassReader(callerRes.classes().get("p.DepMerge$Trigger"))
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String desc, String sig, String[] exc) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitFrame(
                                            int type, int nLocal, Object[] local, int nStack, Object[] stack) {
                                        if ("pick".equals(name)) {
                                            collectFrameTypes(local, mergedLocals);
                                            collectFrameTypes(stack, mergedLocals);
                                        }
                                    }

                                    private void collectFrameTypes(Object[] entries, List<String> out) {
                                        if (entries == null) {
                                            return;
                                        }
                                        for (Object entry : entries) {
                                            if (entry instanceof String s) {
                                                out.add(s);
                                            }
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.EXPAND_FRAMES);
        assertTrue(mergedLocals.contains("dep/Animal"), "expected dep/Animal in frame, got " + mergedLocals);
        assertFalse(mergedLocals.contains("java/lang/Object"), "merged frame must not degrade to java/lang/Object");
    }

    @Test
    void unknownPluginOptionIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> InMemoryCompilerHarness.compile(
                        Map.of("p.Rec", "package p; public record Rec(int x) {}"), "disable=records"),
                "removed disable= option should be rejected as unknown");
        assertThrows(
                IllegalArgumentException.class,
                () -> JabelConfig.parse("debug"),
                "removed debug option should be rejected as unknown");
        assertThrows(
                IllegalArgumentException.class,
                () -> JabelConfig.parse("debug=true"),
                "removed debug=true option should be rejected as unknown");
        assertThrows(
                IllegalArgumentException.class,
                () -> JabelConfig.parse("debug=false"),
                "removed debug=false option should be rejected as unknown");
        assertThrows(
                IllegalArgumentException.class,
                () -> JabelConfig.parse("log=verbose"),
                "invalid log level should be rejected");
        assertEquals(LogLevel.DEBUG, JabelConfig.parse("log=debug").logLevel());
    }

    @Test
    void nonJava8TargetGuardAndLoggingLevelsEndToEnd() {
        InMemoryCompilerHarness.CompilationResult jdk17Res = InMemoryCompilerHarness.compileWithOptions(
                Map.of("p.Jdk17Sample", "package p; public record Jdk17Sample(int x) {}"), List.of("--release", "17"));
        assertTrue(jdk17Res.success(), jdk17Res.formattedDiagnostics());
        assertTrue(
                jdk17Res.diagnostics().stream()
                        .anyMatch(d -> d.getKind() == Diagnostic.Kind.WARNING
                                && d.getMessage(Locale.ROOT)
                                        .contains("[jabel] Jabel is inactive for this compilation")),
                "Expected non-Java-8 inactivity warning, got:\n" + jdk17Res.formattedDiagnostics());
        byte[] jdk17Bytes = jdk17Res.classes().get("p.Jdk17Sample");
        int majorVersion = ((jdk17Bytes[6] & 0xFF) << 8) | (jdk17Bytes[7] & 0xFF);
        assertEquals(Opcodes.V17, majorVersion, "Expected untouched Java 17 classfile version");

        // log=off silences Jabel warnings (both inactivity and CompactMain) while preserving compile errors
        InMemoryCompilerHarness.CompilationResult jdk17OffRes = InMemoryCompilerHarness.compileWithOptions(
                Map.of("p.Jdk17Silent", "package p; public record Jdk17Silent(int x) {}"),
                List.of("--release", "17"),
                "log=off");
        assertTrue(jdk17OffRes.success(), jdk17OffRes.formattedDiagnostics());
        assertFalse(
                jdk17OffRes.diagnostics().stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.WARNING),
                "log=off must silence inactivity warning, got:\n" + jdk17OffRes.formattedDiagnostics());
        assertTrue(jdk17OffRes.output().isEmpty(), "log=off must produce empty notice output");

        InMemoryCompilerHarness.CompilationResult compactOffRes = InMemoryCompilerHarness.compileAndAudit(
                Map.of("m.SilentMain", "package m; public class SilentMain { void main(String[] args) {} }"),
                "log=off");
        assertFalse(
                compactOffRes.diagnostics().stream()
                        .anyMatch(d -> d.getKind() == Diagnostic.Kind.WARNING
                                && d.getMessage(Locale.ROOT).contains("[jabel]")),
                "log=off must silence CompactMain warnings, got:\n" + compactOffRes.formattedDiagnostics());

        InMemoryCompilerHarness.CompilationResult phantomErrOff = InMemoryCompilerHarness.compile(
                Map.of("p.BadPhantom", "package p; public class BadPhantom { Class<?> c = java.lang.Record.class; }"),
                "log=off");
        assertFalse(phantomErrOff.success(), "PhantomSymbolGuard compile errors must not be silenced by log=off");

        // Default WARN produces empty NOTICE output
        InMemoryCompilerHarness.CompilationResult defaultRes = InMemoryCompilerHarness.compileAndAudit(
                Map.of("p.DefaultRec", "package p; public record DefaultRec(int x) {}"));
        assertTrue(defaultRes.output().isEmpty(), "Default WARN level should emit no notice output");

        // log=info emits INFO initialization + compilation summary, no DEBUG/TRACE, no warnings
        InMemoryCompilerHarness.CompilationResult infoRes = InMemoryCompilerHarness.compileAndAudit(
                Map.of("p.InfoRec", "package p; public record InfoRec(int x) {}"), "log=info");
        assertTrue(infoRes.output().contains("[jabel] [INFO] Initialized"), infoRes.output());
        assertTrue(infoRes.output().contains("[jabel] [INFO] Finished compilation"), infoRes.output());
        assertFalse(infoRes.output().contains("[jabel] [DEBUG]"), infoRes.output());
        assertFalse(infoRes.output().contains("[jabel] [TRACE]"), infoRes.output());
        assertFalse(
                infoRes.diagnostics().stream()
                        .anyMatch(d -> d.getKind() == Diagnostic.Kind.NOTE
                                || (d.getKind() == Diagnostic.Kind.WARNING
                                        && d.getMessage(Locale.ROOT).contains("[jabel]"))),
                "INFO logs must not emit javac warnings or NOTE diagnostics:\n" + infoRes.formattedDiagnostics());

        // log=debug emits DEBUG lines, no TRACE lines
        InMemoryCompilerHarness.CompilationResult debugRes = InMemoryCompilerHarness.compileAndAudit(
                Map.of("p.DebugRec", "package p; public record DebugRec(int x) {}"), "log=debug");
        assertTrue(debugRes.output().contains("[jabel] [INFO] Initialized"), debugRes.output());
        assertTrue(debugRes.output().contains("[jabel] [DEBUG] Unlocked"), debugRes.output());
        assertTrue(debugRes.output().contains("[jabel] [DEBUG] Lowered p/DebugRec"), debugRes.output());
        assertFalse(debugRes.output().contains("[jabel] [TRACE]"), debugRes.output());

        // log=trace emits TRACE lines across frontend, lowering, and feature modules
        InMemoryCompilerHarness.CompilationResult traceRes = InMemoryCompilerHarness.compileAndAudit(
                Map.of("p.TraceRec", "package p; public record TraceRec(int x) {}"), "log=trace");
        assertTrue(traceRes.output().contains("[jabel] [TRACE] Injected phantom stub"), traceRes.output());
        assertTrue(traceRes.output().contains("[jabel] [TRACE] RecordFeature: lowered p/TraceRec"), traceRes.output());
        assertTrue(traceRes.output().contains("[jabel] [TRACE] Released SourceFeatures.Lease"), traceRes.output());

        // -Djabel.log fallback and -Xplugin:jabel log=... override
        String previous = System.getProperty(JabelConfig.LOG_LEVEL_PROPERTY);
        try {
            System.setProperty(JabelConfig.LOG_LEVEL_PROPERTY, "info");
            InMemoryCompilerHarness.CompilationResult propRes = InMemoryCompilerHarness.compileAndAudit(
                    Map.of("p.PropRec", "package p; public record PropRec(int x) {}"));
            assertTrue(propRes.output().contains("[jabel] [INFO] Initialized"), propRes.output());

            InMemoryCompilerHarness.CompilationResult overrideRes = InMemoryCompilerHarness.compileAndAudit(
                    Map.of("p.OverrideRec", "package p; public record OverrideRec(int x) {}"), "log=off");
            assertTrue(overrideRes.output().isEmpty(), "-Xplugin:jabel log=off must override -Djabel.log");
        } finally {
            if (previous == null) {
                System.clearProperty(JabelConfig.LOG_LEVEL_PROPERTY);
            } else {
                System.setProperty(JabelConfig.LOG_LEVEL_PROPERTY, previous);
            }
        }
    }

    @Test
    void java9To15ComprehensiveEdgeCases() throws Exception {
        String source = """
            package p;
            import java.util.function.Function;
            import java.util.function.IntSupplier;

            public class Edge9To15 {
                public interface ParentI {
                    private int helper() { return 10; }
                    private int helper(int delta) { return 10 + delta; }
                    private static int staticHelper() { return 5; }
                    default int fromParent() {
                        IntSupplier ref = this::helper;
                        IntSupplier staticRef = ParentI::staticHelper;
                        return ref.getAsInt() + helper(2) + staticRef.getAsInt();
                    }
                }

                public interface ChildI extends ParentI {
                    private int helper() { return 999; }
                    default int fromChild() {
                        return helper() + fromParent();
                    }
                }

                public enum Mode { A, B }

                public static String run(int n, Mode m) throws Exception {
                    Function<String, String> annotatedVar = (@Deprecated var x) -> x + "!";
                    String tb = \"\"\"
                            hello\\
                            world\\s\"\"\";

                    String colonSwitch = switch (n) {
                        case 1, 2: yield "one-two";
                        default: yield "other";
                    };

                    int enumVal = switch (m) {
                        case A -> 1;
                        case B -> 2;
                    };

                    StringBuilder log = new StringBuilder();
                    AutoCloseable r1 = () -> log.append("r1;");
                    try (r1; AutoCloseable r2 = () -> log.append("r2;")) {
                        log.append("body;");
                    }

                    var child = new ChildI() {};
                    return annotatedVar.apply(tb) + "|" + colonSwitch + "|" + enumVal
                            + "|" + log + "|" + child.fromChild();
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Edge9To15", source));
        ClassLoader cl = res.toClassLoader();
        Class<?> cls = cl.loadClass("p.Edge9To15");
        Class<?> modeCls = cl.loadClass("p.Edge9To15$Mode");
        Object modeB = Enum.valueOf(modeCls.asSubclass(Enum.class), "B");
        String out = (String) cls.getMethod("run", int.class, modeCls).invoke(null, 2, modeB);
        assertEquals("helloworld !|one-two|2|body;r2;r1;|1026", out);
    }

    @Test
    void java16To17ComprehensiveEdgeCases() throws Exception {
        String source = """
            package p;
            import java.util.List;

            public class Edge16To17 {
                public interface Tagged {
                    String tag();
                }

                public record AllPrimitives(
                        byte b, short s, char c, int i, long l, float f, double d, boolean bool, String ref
                ) implements Tagged {
                    @Override
                    public String tag() {
                        return "all:" + b + ":" + s + ":" + c + ":" + bool;
                    }
                }

                public record CustomOverride(int x) {
                    @Override
                    public String toString() {
                        return "custom=" + x;
                    }
                }

                public sealed interface Result<T> {
                    record Ok<T>(T value) implements Result<T> {}
                    record Err<T>(String msg) implements Result<T> {}
                }

                public static String run(Object o, Result<String> res) {
                    interface LocalNamed {
                        String wrap(String in);
                    }
                    LocalNamed wrapper = s -> "[" + s + "]";

                    if (!(o instanceof String str && str.length() > 1)) {
                        return "not-long-str";
                    }
                    if (o instanceof List<?> list) {
                        return "list:" + list.size();
                    }
                    CharSequence cs = str;
                    String unconditional = "";
                    if (cs instanceof String obj) {
                        unconditional = obj;
                    }

                    var all = new AllPrimitives((byte) 1, (short) 2, 'Z', 3, 4L, 1.5f, 2.5d, true, "r");
                    var all2 = new AllPrimitives((byte) 1, (short) 2, 'Z', 3, 4L, 1.5f, 2.5d, true, "r");
                    var custom = new CustomOverride(7);

                    String resText;
                    if (res instanceof Result.Ok<String> okVal) {
                        resText = "ok:" + okVal.value();
                    } else if (res instanceof Result.Err<String> errVal) {
                        resText = "err:" + errVal.msg();
                    } else {
                        resText = "unknown";
                    }

                    return wrapper.wrap(unconditional) + "|" + all.tag() + "|" + all.equals(all2)
                            + "|" + (all.hashCode() == all2.hashCode()) + "|" + custom + "|" + resText;
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult compiled =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Edge16To17", source));
        ClassLoader cl = compiled.toClassLoader();
        Class<?> cls = cl.loadClass("p.Edge16To17");
        Class<?> resultCls = cl.loadClass("p.Edge16To17$Result");
        Class<?> okCls = cl.loadClass("p.Edge16To17$Result$Ok");
        Object ok = okCls.getConstructor(Object.class).newInstance("done");

        assertEquals(
                "not-long-str", cls.getMethod("run", Object.class, resultCls).invoke(null, "a", ok));
        assertEquals(
                "[abc]|all:1:2:Z:true|true|true|custom=7|ok:done",
                cls.getMethod("run", Object.class, resultCls).invoke(null, "abc", ok));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void java21SwitchEdgeCases() throws Exception {
        String source = """
            package p;

            public class Edge21 {
                public record Leaf(int v) {}
                public record Mid(Leaf leaf) {}
                public record Outer(Mid mid) {}
                public record Box<T>(T value) {}

                public interface SwitchInInterface {
                    default String classify(Object o) {
                        return switch (o) {
                            case Box(var s) when s instanceof String str -> "box-str:" + str;
                            case Outer(Mid(Leaf(var v))) -> "deep:" + v;
                            case null, default -> "fallback";
                        };
                    }
                }

                public static String charSwitch(Character c) {
                    return switch (c) {
                        case 'A' -> "alpha";
                        case Character ch when ch > 'Z' -> "lower:" + ch;
                        case null, default -> "other";
                    };
                }

                public static String shortSwitch(Short s) {
                    return switch (s) {
                        case 7 -> "seven";
                        case Short sh when sh < 0 -> "neg";
                        case null, default -> "other";
                    };
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult compiled = InMemoryCompilerHarness.compileAndAudit(Map.of(
                "p.Edge21",
                source,
                "p.SwitchImpl",
                "package p; public class SwitchImpl implements Edge21.SwitchInInterface {}"));
        ClassLoader cl = compiled.toClassLoader();
        Class<?> cls = cl.loadClass("p.Edge21");

        assertEquals("alpha", cls.getMethod("charSwitch", Character.class).invoke(null, 'A'));
        assertEquals("lower:b", cls.getMethod("charSwitch", Character.class).invoke(null, 'b'));
        assertEquals("other", cls.getMethod("charSwitch", Character.class).invoke(null, new Object[] {null}));

        assertEquals("seven", cls.getMethod("shortSwitch", Short.class).invoke(null, (short) 7));
        assertEquals("neg", cls.getMethod("shortSwitch", Short.class).invoke(null, (short) -3));

        Object impl = cl.loadClass("p.SwitchImpl").getConstructor().newInstance();
        Method classify = impl.getClass().getMethod("classify", Object.class);
        Object box = cl.loadClass("p.Edge21$Box").getConstructor(Object.class).newInstance("hi");
        Object leafObj = cl.loadClass("p.Edge21$Leaf").getConstructor(int.class).newInstance(77);
        Object midObj =
                cl.loadClass("p.Edge21$Mid").getConstructor(leafObj.getClass()).newInstance(leafObj);
        Object outerObj =
                cl.loadClass("p.Edge21$Outer").getConstructor(midObj.getClass()).newInstance(midObj);

        assertEquals("box-str:hi", classify.invoke(impl, box));
        assertEquals("deep:77", classify.invoke(impl, outerObj));
        assertEquals("fallback", classify.invoke(impl, new Object[] {null}));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_22)
    void java22UnnamedAllPositions() throws Exception {
        String source = """
            package p;
            import java.util.List;
            import java.util.function.BiFunction;

            public class Edge22 {
                public sealed interface Node permits LeafNode, PairNode {}
                public record LeafNode(int x) implements Node {}
                public record PairNode(Node a, Node b) implements Node {}

                public static int unnamedAllPositions(List<String> items, Node node) throws Exception {
                    int sum = 0;
                    for (var _ : items) {
                        sum += 1;
                    }
                    for (int i = 0, _ = sum++; i < 2; i++) {
                        sum += 10;
                    }
                    AutoCloseable closeable = () -> {};
                    try (var _ = closeable) {
                        sum += 100;
                    }
                    BiFunction<String, Integer, Integer> fn = (_, y) -> y * 2;
                    sum += fn.apply("ignored", 5);

                    int nodeScore = switch (node) {
                        case LeafNode _ -> 3;
                        case PairNode(_, _) -> 9;
                    };
                    return sum + nodeScore;
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult compiled =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Edge22", source));
        ClassLoader cl = compiled.toClassLoader();
        Class<?> cls = cl.loadClass("p.Edge22");
        Class<?> nodeCls = cl.loadClass("p.Edge22$Node");
        Object leaf =
                cl.loadClass("p.Edge22$LeafNode").getConstructor(int.class).newInstance(1);
        Object pair = cl.loadClass("p.Edge22$PairNode")
                .getConstructor(nodeCls, nodeCls)
                .newInstance(leaf, leaf);
        assertEquals(
                136, cls.getMethod("unnamedAllPositions", List.class, nodeCls).invoke(null, List.of("x", "y"), leaf));
        assertEquals(
                142, cls.getMethod("unnamedAllPositions", List.class, nodeCls).invoke(null, List.of("x", "y"), pair));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_25)
    void java25EdgeCasesFlexibleConstructorsAndPrivatePermits() throws Exception {
        String source = """
            package p;

            /// Markdown documentation comment (JEP 467)
            public class Edge25 {
                public sealed static class SealedOuter permits SealedOuter.PrivateSub {
                    private static final class PrivateSub extends SealedOuter {}
                    public static SealedOuter makePrivate() {
                        return new PrivateSub();
                    }
                }

                public static class Base {
                    public final int baseVal;
                    public Base(int v) {
                        this.baseVal = v;
                    }
                }

                public static class ComplexChild extends Base {
                    public final int computed;
                    public final boolean recovered;

                    public ComplexChild(String input) {
                        int parsed;
                        boolean rec = false;
                        try {
                            parsed = Integer.parseInt(input);
                        } catch (NumberFormatException ex) {
                            parsed = -1;
                            rec = true;
                        }
                        if (parsed < 0) {
                            this.computed = 0;
                        } else {
                            this.computed = parsed * 3;
                        }
                        this.recovered = rec;
                        super(parsed);
                    }

                    public ComplexChild(int raw, boolean delegatePath) {
                        if (!delegatePath) {
                            throw new IllegalStateException("must delegate");
                        }
                        String normalized = Integer.toString(raw + 1);
                        this(normalized);
                    }
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult compiled =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Edge25", source));
        ClassLoader cl = compiled.toClassLoader();
        Class<?> sealedOuter = cl.loadClass("p.Edge25$SealedOuter");
        assertTrue(sealedOuter.isInstance(sealedOuter.getMethod("makePrivate").invoke(null)));

        Class<?> childCls = cl.loadClass("p.Edge25$ComplexChild");
        Object c1 = childCls.getConstructor(String.class).newInstance("4");
        assertEquals(12, childCls.getField("computed").get(c1));
        assertEquals(false, childCls.getField("recovered").get(c1));
        assertEquals(4, childCls.getField("baseVal").get(c1));

        Object c2 = childCls.getConstructor(String.class).newInstance("bad");
        assertEquals(0, childCls.getField("computed").get(c2));
        assertEquals(true, childCls.getField("recovered").get(c2));
        assertEquals(-1, childCls.getField("baseVal").get(c2));

        Object c3 = childCls.getConstructor(int.class, boolean.class).newInstance(9, true);
        assertEquals(30, childCls.getField("computed").get(c3));
        assertEquals(10, childCls.getField("baseVal").get(c3));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_25)
    void java25FlexibleConstructorsInnerLocalAnonAndRecord() throws Exception {
        String source = """
            package p;

            public class FlexMore {
                public static class OuterBase {
                    public final int total;
                    public OuterBase(int total) {
                        this.total = total;
                    }
                }

                public class InnerChild extends OuterBase {
                    public final int localCopy;
                    public InnerChild(int x) {
                        int doubled = x * 2;
                        if (doubled <= 0) {
                            throw new IllegalArgumentException("non-positive");
                        }
                        this.localCopy = doubled + 1;
                        super(doubled);
                    }
                }

                public record ValidatedPair(int a, int b) {
                    public ValidatedPair(String s) {
                        int len = s == null ? -1 : s.trim().length();
                        if (len <= 0) {
                            throw new IllegalArgumentException("blank");
                        }
                        this(len, len * 10);
                    }
                }

                public static int runLocalAndAnon(int v) {
                    class LocalChild extends OuterBase {
                        final int tag;
                        LocalChild(int in) {
                            int adjusted = in + 3;
                            this.tag = adjusted * 2;
                            super(adjusted);
                        }
                    }
                    OuterBase anon = new OuterBase(v + 5) {};
                    LocalChild lc = new LocalChild(v);
                    return lc.tag + lc.total + anon.total;
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult compiled =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.FlexMore", source));
        ClassLoader cl = compiled.toClassLoader();
        Class<?> outerCls = cl.loadClass("p.FlexMore");
        Object outer = outerCls.getConstructor().newInstance();

        Class<?> innerCls = cl.loadClass("p.FlexMore$InnerChild");
        Object inner = innerCls.getConstructor(outerCls, int.class).newInstance(outer, 4);
        assertEquals(9, innerCls.getField("localCopy").get(inner));
        assertEquals(8, innerCls.getField("total").get(inner));

        Class<?> recCls = cl.loadClass("p.FlexMore$ValidatedPair");
        Object rec = recCls.getConstructor(String.class).newInstance("  abc ");
        assertEquals(3, recCls.getMethod("a").invoke(rec));
        assertEquals(30, recCls.getMethod("b").invoke(rec));

        // v = 2 -> adjusted=5, tag=10, total=5, anon=7 -> 22
        assertEquals(22, outerCls.getMethod("runLocalAndAnon", int.class).invoke(null, 2));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_25)
    void java25PrimitivePatternsInstanceofAndSwitch() throws Exception {
        String source = """
            package p;

            public class PrimPatterns {
                public static String checkInt(int x) {
                    if (x instanceof byte b) return "byte:" + b;
                    if (x instanceof short s) return "short:" + s;
                    if (x instanceof char c) return "char:" + (int) c;
                    if (x instanceof float f) return "float:" + f;
                    return "int:" + x;
                }

                public static String checkLong(long x) {
                    if (x instanceof byte b) return "byte:" + b;
                    if (x instanceof int i) return "int:" + i;
                    if (x instanceof double d) return "double:" + d;
                    return "long:" + x;
                }

                public static String checkFloat(float f) {
                    if (f instanceof byte b) return "byte:" + b;
                    if (f instanceof int i) return "int:" + i;
                    if (f instanceof long l) return "long:" + l;
                    return "float:" + f;
                }

                public static String checkDouble(double d) {
                    if (d instanceof int i) return "int:" + i;
                    if (d instanceof long l) return "long:" + l;
                    if (d instanceof float f) return "float:" + f;
                    return "double:" + d;
                }

                public static String switchBoolean(boolean b) {
                    return switch (b) {
                        case true -> "yes";
                        case false -> "no";
                    };
                }

                public static String switchLong(long v) {
                    return switch (v) {
                        case 0L -> "zero";
                        case 10_000_000_000L -> "ten-billion";
                        case int i when i > 0 -> "pos-int:" + i;
                        case int i -> "int:" + i;
                        case long l -> "long:" + l;
                    };
                }

                public static String switchDouble(double d) {
                    return switch (d) {
                        case -0.0d -> "neg-zero";
                        case 0.0d -> "pos-zero";
                        case int i -> "int:" + i;
                        case float f -> "float:" + f;
                        case double other -> "double:" + other;
                    };
                }

                public static String switchIntNarrow(int x) {
                    return switch (x) {
                        case byte b -> "byte:" + b;
                        case short s -> "short:" + s;
                        case char c -> "char:" + (int) c;
                        case int i -> "int:" + i;
                    };
                }

                public static String switchBoxedDouble(Double d) {
                    return switch (d) {
                        case null -> "null";
                        case 1.5 -> "one-half";
                        case double v when v instanceof int i -> "int:" + i;
                        case double other -> "double:" + other;
                    };
                }

                public static String switchObjectWithPrim(Object o) {
                    return switch (o) {
                        case null -> "null";
                        case boolean b -> "bool:" + b;
                        case int i -> "int:" + i;
                        case double d -> "double:" + d;
                        default -> "other:" + o;
                    };
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult compiled =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.PrimPatterns", source));
        ClassLoader cl = compiled.toClassLoader();
        Class<?> cls = cl.loadClass("p.PrimPatterns");

        Method checkInt = cls.getMethod("checkInt", int.class);
        assertEquals("byte:10", checkInt.invoke(null, 10));
        assertEquals("short:1000", checkInt.invoke(null, 1000));
        assertEquals("char:40000", checkInt.invoke(null, 40_000));
        assertEquals("float:100000.0", checkInt.invoke(null, 100_000));
        assertEquals("int:" + Integer.MAX_VALUE, checkInt.invoke(null, Integer.MAX_VALUE));

        Method checkLong = cls.getMethod("checkLong", long.class);
        assertEquals("byte:5", checkLong.invoke(null, 5L));
        assertEquals("int:100000", checkLong.invoke(null, 100_000L));
        assertEquals("double:1.0E10", checkLong.invoke(null, 10_000_000_000L));
        assertEquals("long:" + Long.MAX_VALUE, checkLong.invoke(null, Long.MAX_VALUE));

        Method checkFloat = cls.getMethod("checkFloat", float.class);
        assertEquals("byte:7", checkFloat.invoke(null, 7.0f));
        assertEquals("int:1000", checkFloat.invoke(null, 1000.0f));
        assertEquals("long:2147483648", checkFloat.invoke(null, 0x1.0p31f));
        assertEquals("float:-0.0", checkFloat.invoke(null, -0.0f));
        assertEquals("float:NaN", checkFloat.invoke(null, Float.NaN));
        assertEquals("float:" + ((float) Long.MAX_VALUE), checkFloat.invoke(null, (float) Long.MAX_VALUE));

        Method checkDouble = cls.getMethod("checkDouble", double.class);
        assertEquals("int:42", checkDouble.invoke(null, 42.0d));
        assertEquals("long:10000000000", checkDouble.invoke(null, 10_000_000_000.0d));
        assertEquals("float:-0.0", checkDouble.invoke(null, -0.0d));
        assertEquals("float:NaN", checkDouble.invoke(null, Double.NaN));
        assertEquals("float:9.223372E18", checkDouble.invoke(null, 0x1.0p63d));
        assertEquals("double:0.1", checkDouble.invoke(null, 0.1d));

        Method swBool = cls.getMethod("switchBoolean", boolean.class);
        assertEquals("yes", swBool.invoke(null, true));
        assertEquals("no", swBool.invoke(null, false));

        Method swLong = cls.getMethod("switchLong", long.class);
        assertEquals("zero", swLong.invoke(null, 0L));
        assertEquals("ten-billion", swLong.invoke(null, 10_000_000_000L));
        assertEquals("pos-int:500", swLong.invoke(null, 500L));
        assertEquals("int:-5", swLong.invoke(null, -5L));
        assertEquals("long:" + Long.MAX_VALUE, swLong.invoke(null, Long.MAX_VALUE));

        Method swDouble = cls.getMethod("switchDouble", double.class);
        assertEquals("neg-zero", swDouble.invoke(null, -0.0d));
        assertEquals("pos-zero", swDouble.invoke(null, +0.0d));
        assertEquals("int:12", swDouble.invoke(null, 12.0d));
        assertEquals("float:1.5", swDouble.invoke(null, 1.5d));
        assertEquals("float:NaN", swDouble.invoke(null, Double.NaN));
        assertEquals("double:0.1", swDouble.invoke(null, 0.1d));

        Method swIntNarrow = cls.getMethod("switchIntNarrow", int.class);
        assertEquals("byte:-1", swIntNarrow.invoke(null, -1));
        assertEquals("short:300", swIntNarrow.invoke(null, 300));
        assertEquals("char:40000", swIntNarrow.invoke(null, 40_000));
        assertEquals("int:100000", swIntNarrow.invoke(null, 100_000));

        Method swBoxedDouble = cls.getMethod("switchBoxedDouble", Double.class);
        assertEquals("null", swBoxedDouble.invoke(null, new Object[] {null}));
        assertEquals("one-half", swBoxedDouble.invoke(null, 1.5d));
        assertEquals("int:7", swBoxedDouble.invoke(null, 7.0d));
        assertEquals("double:0.1", swBoxedDouble.invoke(null, 0.1d));

        Method swObj = cls.getMethod("switchObjectWithPrim", Object.class);
        assertEquals("null", swObj.invoke(null, new Object[] {null}));
        assertEquals("bool:true", swObj.invoke(null, Boolean.TRUE));
        assertEquals("int:9", swObj.invoke(null, 9));
        assertEquals("double:2.5", swObj.invoke(null, 2.5d));
        assertEquals("other:hi", swObj.invoke(null, "hi"));

        // Verify ExactConversionsSupport cannot be directly referenced by user source
        InMemoryCompilerHarness.CompilationResult badExact = InMemoryCompilerHarness.compile(Map.of(
                "p.BadExact",
                "package p; public class BadExact { boolean b ="
                        + " java.lang.runtime.ExactConversionsSupport.isIntToByteExact(1); }"));
        assertFalse(badExact.success());
        assertTrue(badExact.formattedDiagnostics().contains("Cannot directly reference"));
    }

    @Test
    void suppressesDeprecationWarningOnImportJava9() {
        Map<String, String> sources = Map.of("b.Consumer", """
            package b;
            import java.io.StringBufferInputStream;
            @SuppressWarnings("deprecation")
            public class Consumer {
                StringBufferInputStream ref;
            }
            """);
        List<String> lintOptions = List.of("-Xlint:deprecation", "-Xlint:-options", "-Werror");

        InMemoryCompilerHarness.CompilationResult enabled =
                InMemoryCompilerHarness.compileWithOptions(sources, lintOptions);
        assertTrue(
                enabled.success(),
                "Expected no deprecation warning on import, got:\n" + enabled.formattedDiagnostics());
        assertFalse(
                enabled.formattedDiagnostics().contains("StringBufferInputStream"),
                "Unexpected deprecation diagnostic:\n" + enabled.formattedDiagnostics());
    }

    @Test
    void compactMainBridgingAndWarnings() throws Exception {
        Map<String, String> validSources = Map.of(
                "m.InstanceMain", """
                package m;
                public class InstanceMain {
                    public static String last = "";
                    void main() {
                        last = "instance-no-arg";
                    }
                }
                """,
                "m.StaticNoArgMain", """
                package m;
                public class StaticNoArgMain {
                    public static String last = "";
                    static void main() {
                        last = "static-no-arg";
                    }
                }
                """,
                "m.PkgPrivateArgsMain", """
                package m;
                public class PkgPrivateArgsMain {
                    public static String last = "";
                    static void main(String[] args) {
                        last = "pkg-args:" + args.length;
                    }
                }
                """,
                "m.ProtectedArgsMain", """
                package m;
                public class ProtectedArgsMain {
                    public static String last = "";
                    protected static void main(String[] args) {
                        last = "protected-args:" + args[0];
                    }
                }
                """);

        InMemoryCompilerHarness.CompilationResult validRes = InMemoryCompilerHarness.compileAndAudit(validSources);
        ClassLoader cl = validRes.toClassLoader();

        Class<?> instCls = cl.loadClass("m.InstanceMain");
        Method instMain = instCls.getMethod("main", String[].class);
        assertTrue(Modifier.isPublic(instMain.getModifiers()) && Modifier.isStatic(instMain.getModifiers()));
        instMain.invoke(null, (Object) new String[0]);
        assertEquals("instance-no-arg", instCls.getField("last").get(null));

        Class<?> staticCls = cl.loadClass("m.StaticNoArgMain");
        staticCls.getMethod("main", String[].class).invoke(null, (Object) new String[0]);
        assertEquals("static-no-arg", staticCls.getField("last").get(null));

        Class<?> pkgCls = cl.loadClass("m.PkgPrivateArgsMain");
        Method pkgMain = pkgCls.getMethod("main", String[].class);
        assertTrue(Modifier.isPublic(pkgMain.getModifiers()));
        pkgMain.invoke(null, (Object) new String[] {"a", "b"});
        assertEquals("pkg-args:2", pkgCls.getField("last").get(null));

        Class<?> protCls = cl.loadClass("m.ProtectedArgsMain");
        Method protMain = protCls.getMethod("main", String[].class);
        assertTrue(Modifier.isPublic(protMain.getModifiers()));
        protMain.invoke(null, (Object) new String[] {"hi"});
        assertEquals("protected-args:hi", protCls.getField("last").get(null));

        // Verify unbridgeable entry points warn cleanly and still pass strict Java 8 audit
        Map<String, String> warnSources = Map.of(
                "m.InstanceArgsMain", """
                package m;
                public class InstanceArgsMain {
                    void main(String[] args) {}
                }
                """,
                "m.PrivateCtorInstanceMain", """
                package m;
                public class PrivateCtorInstanceMain {
                    private PrivateCtorInstanceMain() {}
                    void main() {}
                }
                """,
                "m.AbstractInstanceMain", """
                package m;
                public abstract class AbstractInstanceMain {
                    void main() {}
                }
                """,
                "m.PrivateStaticCollision", """
                package m;
                public class PrivateStaticCollision {
                    static void main() {}
                    private static void main(String[] args) {}
                }
                """);
        InMemoryCompilerHarness.CompilationResult warnRes = InMemoryCompilerHarness.compileAndAudit(warnSources);
        List<String> warningMessages = warnRes.diagnostics().stream()
                .filter(d -> d.getKind() == Diagnostic.Kind.WARNING)
                .map(d -> d.getMessage(Locale.ROOT))
                .toList();
        assertTrue(
                warningMessages.stream()
                        .anyMatch(m -> m.contains("m.InstanceArgsMain") && m.contains("signature collision")),
                "Expected signature collision warning for InstanceArgsMain, got: " + warningMessages);
        assertTrue(
                warningMessages.stream()
                        .anyMatch(m -> m.contains("m.PrivateCtorInstanceMain") && m.contains("no-arg constructor")),
                "Expected no-arg constructor warning for PrivateCtorInstanceMain, got: " + warningMessages);
        assertTrue(
                warningMessages.stream()
                        .anyMatch(m -> m.contains("m.AbstractInstanceMain") && m.contains("no-arg constructor")),
                "Expected no-arg constructor warning for AbstractInstanceMain, got: " + warningMessages);
        assertTrue(
                warningMessages.stream()
                        .anyMatch(m -> m.contains("m.PrivateStaticCollision") && m.contains("signature collision")),
                "Expected signature collision warning for PrivateStaticCollision, got: " + warningMessages);
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_25)
    void compactSourceFilesJava25() throws Exception {
        String instanceCompact = """
            static String output = "";

            void main() {
                var list = new ArrayList<String>();
                var map = new HashMap<String, Integer>();
                list.add("jabel");
                map.put("v", 25);
                Helper h = new Helper();
                output = h.format(list.get(0), map.get("v"));
            }

            class Helper {
                String format(String s, int v) {
                    return s + "-" + v;
                }
            }
            """;
        InMemoryCompilerHarness.CompilationResult res1 =
                InMemoryCompilerHarness.compileAndAudit(Map.of("CompactInstanceApp", instanceCompact));
        Class<?> cls1 = res1.toClassLoader().loadClass("CompactInstanceApp");
        Method m1 = cls1.getDeclaredMethod("main", String[].class);
        assertTrue(Modifier.isPublic(m1.getModifiers()) && Modifier.isStatic(m1.getModifiers()));
        m1.setAccessible(true);
        m1.invoke(null, (Object) new String[0]);
        var outField = cls1.getDeclaredField("output");
        outField.setAccessible(true);
        assertEquals("jabel-25", outField.get(null));

        String staticCompact = """
            static String result = "";

            static void main() {
                var set = new LinkedHashSet<String>();
                set.add("compact-static");
                result = String.join(",", set);
            }
            """;
        InMemoryCompilerHarness.CompilationResult res2 =
                InMemoryCompilerHarness.compileAndAudit(Map.of("CompactStaticApp", staticCompact));
        Class<?> cls2 = res2.toClassLoader().loadClass("CompactStaticApp");
        Method m2 = cls2.getDeclaredMethod("main", String[].class);
        m2.setAccessible(true);
        m2.invoke(null, (Object) new String[0]);
        var resField = cls2.getDeclaredField("result");
        resField.setAccessible(true);
        assertEquals("compact-static", resField.get(null));

        // Java 25 IO helper must remain rejected under --release 8
        InMemoryCompilerHarness.CompilationResult ioRejected =
                InMemoryCompilerHarness.compile(Map.of("BadCompactIo", """
                    void main() {
                        IO.println("nope");
                    }
                    """));
        assertFalse(ioRejected.success(), "Expected java.lang.IO to be rejected under --release 8");
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_22)
    void unnamedVariablesEmitZeroUnderscoreWarnings() {
        String source = """
            package p;
            import java.util.List;
            import java.util.function.BiFunction;

            public class CleanUnderscore {
                public record Pair(int a, int b) {}

                public static int run(List<String> items, Object o) throws Exception {
                    int _ = 42;
                    int total = 0;
                    for (var _ : items) {
                        total++;
                    }
                    AutoCloseable r = () -> {};
                    try (var _ = r) {
                        if (o instanceof Pair(int a, int _)) {
                            total += a;
                        }
                    } catch (RuntimeException _) {
                        total -= 1;
                    }
                    BiFunction<String, Integer, Integer> fn = (_, v) -> v * 2;
                    total += fn.apply("x", 3);
                    total += switch (o) {
                        case Pair _ -> 10;
                        default -> 0;
                    };
                    return total;
                }
            }
            """;
        InMemoryCompilerHarness.CompilationResult res = InMemoryCompilerHarness.compileWithOptions(
                Map.of("p.CleanUnderscore", source), List.of("-Xlint:-options", "-Werror"));
        assertTrue(res.success(), "Expected zero underscore warnings, got:\n" + res.formattedDiagnostics());
        List<String> warnings = res.diagnostics().stream()
                .filter(d -> d.getKind() == Diagnostic.Kind.WARNING)
                .map(d -> d.getMessage(Locale.ROOT))
                .toList();
        assertTrue(warnings.isEmpty(), "Expected no warnings at all, got: " + warnings);

        InMemoryCompilerHarness.CompilationResult invalidUnderscore =
                InMemoryCompilerHarness.compile(Map.of("p.InvalidUnderscore", "package p; public class _ {}"));
        assertFalse(invalidUnderscore.success());
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void java21Pr188SwitchAndInitEdgeCases() throws Exception {
        String source = """
            package p;

            public class Pr188Switch21 {
                public enum InitDeadlockTest {
                    START, END;
                    public static final String MSG = describe(START);
                    public static String describe(InitDeadlockTest v) {
                        return switch (v) {
                            case START -> "starting";
                            case END -> "ending";
                            case null -> "unknown";
                        };
                    }
                }

                public enum Day { MON, TUE, WED, THU, FRI, SAT, SUN }
                public sealed interface Geometry permits Point, Triangle {}
                public record Point(int x, int y) implements Geometry {}
                public record Triangle(Point a, Point b, Point c) implements Geometry {}

                public static class Builder {
                    public int n = InitDeadlockTest.START.ordinal();
                    public Builder build(Object o) {
                        n++;
                        return this;
                    }
                }

                public static String enumWithNullAndPattern(Day day) {
                    return switch (day) {
                        case SAT, Day.SUN -> "weekend";
                        case null -> "<unknown>";
                        case MON, TUE, WED, THU, FRI -> "weekday";
                        case Day d -> "other:" + d;
                    };
                }

                public static String mixedCaseType(Object msg) {
                    String v;
                    switch (msg) {
                        case Day.MON:
                            v = "Monday?";
                            break;
                        case Point(int x, int y) when x > 100:
                            v = "Far:" + x + "," + y;
                        case null:
                            throw new RuntimeException("null-or-far");
                        case String s:
                            v = "Message:" + s;
                        default:
                            v = "Other";
                    }
                    return v;
                }

                public static int sealedColonYield(Geometry g) {
                    return switch (g) {
                        case Point(int x, int y) when x == 0 && y == 0: {
                            yield 0;
                        }
                        case Point(int x, int y):
                            yield x + y;
                        case Triangle(Point p, Point(int bx, int by), Point(int cx, int cy)): {
                            yield p.x() * p.y() + bx * by + cx * cy;
                        }
                    };
                }

                public static int[] arrayAndMethodAndIfAndNested(Object obj, Object inner) {
                    int[] arr = new int[]{
                            switch (obj) { case String s -> s.length(); default -> 0; },
                            new Builder().build(1).build(switch (obj) {
                                case String s when s.length() > 5 -> s.length() - 5;
                                case String s -> s.length();
                                case Integer i -> i;
                                default -> 99;
                            }).build(4).n
                    };
                    int inIf = (switch (obj) {
                        case null -> -1;
                        case Integer i -> i;
                        default -> 1;
                    } > 0) ? 10 : -10;
                    String nested = switch (obj) {
                        case String s -> switch (inner) {
                            case Integer i -> "S+I:" + s + i;
                            default -> switch (inner) {
                                case Long l -> "S+L:" + s + l;
                                default -> "S+O";
                            };
                        };
                        default -> "O";
                    };
                    return new int[]{arr[0], arr[1], inIf, nested.length()};
                }
            }
            """;

        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Pr188Switch21", source));
        ClassLoader cl = res.toClassLoader();
        Class<?> cls = cl.loadClass("p.Pr188Switch21");
        Class<?> initCls = cl.loadClass("p.Pr188Switch21$InitDeadlockTest");
        assertEquals("starting", initCls.getField("MSG").get(null));

        Class<?> dayCls = cl.loadClass("p.Pr188Switch21$Day");
        Object mon = Enum.valueOf(dayCls.asSubclass(Enum.class), "MON");
        Object sat = Enum.valueOf(dayCls.asSubclass(Enum.class), "SAT");
        Object sun = Enum.valueOf(dayCls.asSubclass(Enum.class), "SUN");
        Method enumMethod = cls.getMethod("enumWithNullAndPattern", dayCls);
        assertEquals("weekend", enumMethod.invoke(null, sat));
        assertEquals("weekend", enumMethod.invoke(null, sun));
        assertEquals("<unknown>", enumMethod.invoke(null, new Object[] {null}));
        assertEquals("weekday", enumMethod.invoke(null, mon));

        Class<?> pointCls = cl.loadClass("p.Pr188Switch21$Point");
        Object farPoint = pointCls.getConstructor(int.class, int.class).newInstance(150, 2);
        Object nearPoint = pointCls.getConstructor(int.class, int.class).newInstance(3, 4);
        Method mixed = cls.getMethod("mixedCaseType", Object.class);
        assertEquals("Monday?", mixed.invoke(null, mon));
        assertThrows(InvocationTargetException.class, () -> mixed.invoke(null, farPoint));
        assertThrows(InvocationTargetException.class, () -> mixed.invoke(null, new Object[] {null}));
        assertEquals("Other", mixed.invoke(null, "hi"));
        assertEquals("Other", mixed.invoke(null, nearPoint));

        Class<?> geomCls = cl.loadClass("p.Pr188Switch21$Geometry");
        Class<?> triCls = cl.loadClass("p.Pr188Switch21$Triangle");
        Object origin = pointCls.getConstructor(int.class, int.class).newInstance(0, 0);
        Object tri = triCls.getConstructor(pointCls, pointCls, pointCls)
                .newInstance(
                        pointCls.getConstructor(int.class, int.class).newInstance(2, 3),
                        nearPoint,
                        pointCls.getConstructor(int.class, int.class).newInstance(5, 6));
        Method sealedMethod = cls.getMethod("sealedColonYield", geomCls);
        assertEquals(0, sealedMethod.invoke(null, origin));
        assertEquals(7, sealedMethod.invoke(null, nearPoint));
        assertEquals(48, sealedMethod.invoke(null, tri));

        int[] combined = (int[]) cls.getMethod("arrayAndMethodAndIfAndNested", Object.class, Object.class)
                .invoke(null, "abc", 7L);
        assertEquals(3, combined[0]);
        assertEquals(3, combined[1]);
        assertEquals(10, combined[2]);
        assertEquals("S+L:abc7".length(), combined[3]);
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_25)
    void java25Pr188FloatSwitchAndFlexibleCtorEdgeCases() throws Exception {
        String source = """
            package p;

            public class Pr188Edge25 {
                public static String floatSwitchWithNullAndGuardMutation(Float day) {
                    return switch (day) {
                        case 6f, 7f -> "weekend";
                        case null -> "<unknown>";
                        case 1f, 2f, 3f, 4f, 5f -> "weekday";
                        case Float f when f < 0 -> (day = 10f) + " ";
                        default -> "<not a day>";
                    };
                }

                public static class Parent {
                    public final int value;
                    public Parent(int value) {
                        this.value = value;
                    }
                }

                public static class ComplexPrologue extends Parent {
                    public ComplexPrologue(int n) {
                        if (n < 0) throw new IllegalArgumentException();
                        int sum = 0;
                        for (int i = 0; i < n; i++) {
                            if (i % 2 == 0) {
                                sum += i;
                            }
                        }
                        super(sum > 100 ? 100 : sum);
                    }
                }

                public static class ManyLocals extends Parent {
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

                public static class SpoofChild extends Parent {
                    public boolean spoofed;
                    public SpoofChild(int value) {
                        super(value);
                    }
                    public SpoofChild(Object[] args) {
                        boolean s = false;
                        if (args.length > 0) s = true;
                        this(0);
                        spoofed = s;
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
            }
            """;

        InMemoryCompilerHarness.CompilationResult res =
                InMemoryCompilerHarness.compileAndAudit(Map.of("p.Pr188Edge25", source));
        ClassLoader cl = res.toClassLoader();
        Class<?> cls = cl.loadClass("p.Pr188Edge25");

        Method fsw = cls.getMethod("floatSwitchWithNullAndGuardMutation", Float.class);
        assertEquals("weekend", fsw.invoke(null, 6.0f));
        assertEquals("<unknown>", fsw.invoke(null, new Object[] {null}));
        assertEquals("weekday", fsw.invoke(null, 3.0f));
        assertEquals("10.0 ", fsw.invoke(null, -2.5f));
        assertEquals("<not a day>", fsw.invoke(null, 9.0f));

        Class<?> cpCls = cl.loadClass("p.Pr188Edge25$ComplexPrologue");
        Object cp = cpCls.getConstructor(int.class).newInstance(10);
        assertEquals(20, cpCls.getField("value").get(cp));

        Class<?> mlCls = cl.loadClass("p.Pr188Edge25$ManyLocals");
        Object ml = mlCls.getConstructor(int.class, int.class).newInstance(10, 4);
        assertEquals(14, mlCls.getField("value").get(ml));
        assertEquals("10/4", mlCls.getField("label").get(ml));
        assertEquals(2.5d, mlCls.getField("ratio").get(ml));

        Class<?> spCls = cl.loadClass("p.Pr188Edge25$SpoofChild");
        Object sp1 = spCls.getConstructor(int.class).newInstance(99);
        assertEquals(99, spCls.getField("value").get(sp1));
        assertEquals(false, spCls.getField("spoofed").get(sp1));

        Object sp2 = spCls.getConstructor(Object[].class).newInstance((Object) new Object[] {"x"});
        assertEquals(0, spCls.getField("value").get(sp2));
        assertEquals(true, spCls.getField("spoofed").get(sp2));

        Object sp3 = spCls.getConstructor(Object[].class, Void.class).newInstance(new Object[] {77}, null);
        assertEquals(77, spCls.getField("value").get(sp3));
        assertEquals(true, spCls.getField("spoofed").get(sp3));

        Object sp4 = spCls.getConstructor(String.class).newInstance("55");
        assertEquals(55, spCls.getField("value").get(sp4));
    }

    private static boolean hasPermittedSubclasses(byte[] bytes) {
        AtomicBoolean found = new AtomicBoolean(false);
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitPermittedSubclass(String permittedSubclass) {
                                found.set(true);
                            }
                        },
                        0);
        return found.get();
    }
}
