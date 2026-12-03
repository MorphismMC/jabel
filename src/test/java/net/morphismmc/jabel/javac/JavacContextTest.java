package net.morphismmc.jabel.javac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.util.JavacTask;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.tools.DiagnosticCollector;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import net.morphismmc.jabel.InMemoryCompilerHarness;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.LogLevel;
import org.junit.jupiter.api.Test;

class JavacContextTest {

    private static JavacTask newTask(String... options) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        var fm = compiler.getStandardFileManager(diags, Locale.ROOT, StandardCharsets.UTF_8);
        return (JavacTask) compiler.getTask(null, fm, diags, List.of(options), null, List.of());
    }

    @Test
    void featureTableIsCachedPerCompilerClassLoaderAndRefCountsLeases() {
        JavacTask task1 = newTask("--release", "8");
        JavacTask task2 = newTask("--release", "8");

        JavacContext c1 = JavacContext.of(task1);
        JavacContext c2 = JavacContext.of(task2);
        assertSame(c1.features(), c2.features(), "Contexts on the same compiler ClassLoader must share feature map");
        assertEquals("JDK1_8", c1.targetName());

        JavacContext.FeatureHandle records = c1.features().get("RECORDS");
        assertNotNull(records);
        String originalMinLevel = records.minLevel();
        assertEquals("JDK16", originalMinLevel);

        SourceFeatures.Lease lease1 = SourceFeatures.unlock(c1.features(), Set.of("RECORDS"));
        assertEquals("JDK8", records.minLevel());

        SourceFeatures.Lease lease2 = SourceFeatures.unlock(c2.features(), Set.of("RECORDS"));
        assertEquals("JDK8", records.minLevel());

        lease1.close();
        lease1.close(); // idempotent close must not double-decrement refCount
        assertEquals("JDK8", records.minLevel(), "Feature must remain unlocked while second lease is active");

        lease2.close();
        assertEquals(originalMinLevel, records.minLevel(), "Feature minLevel must restore when last lease closes");
    }

    @Test
    void compilationRestoresFeatureLevelsAfterBothSuccessAndFailure() {
        JavacTask probeTask = newTask("--release", "8");
        JavacContext.FeatureHandle records =
                JavacContext.of(probeTask).features().get("RECORDS");
        assertNotNull(records);
        String baseline = records.minLevel();

        var ok = InMemoryCompilerHarness.compileAndAudit(Map.of("p.OkRec", "package p; public record OkRec(int x) {}"));
        assertTrue(ok.success());
        assertEquals(baseline, records.minLevel(), "minLevel must restore after successful compilation");

        var semanticErr = InMemoryCompilerHarness.compile(
                Map.of("p.BadRec", "package p; public record BadRec(int x) { UndefinedType u; }"));
        assertFalse(semanticErr.success());
        assertEquals(baseline, records.minLevel(), "minLevel must restore after semantic compilation error");

        var syntaxErr = InMemoryCompilerHarness.compile(Map.of("p.Broken", "package p; public record Broken(int x {"));
        assertFalse(syntaxErr.success());
        assertEquals(baseline, records.minLevel(), "minLevel must restore after syntax compilation error");
    }

    @Test
    void targetNameReflectsReleaseOptionAndCachesLookup() {
        JavacContext release8 = JavacContext.of(newTask("--release", "8"));
        assertEquals("JDK1_8", release8.targetName());
        assertEquals("JDK1_8", release8.targetName());

        JavacContext release17 = JavacContext.of(newTask("--release", "17"));
        assertEquals("JDK1_17", release17.targetName());
    }

    @Test
    void replaceFileManagerUpdatesContextAndLiveComponents() throws Exception {
        JavacTask task = newTask("--release", "8");
        JavacContext ctx = JavacContext.of(task);
        JavaFileManager original = ctx.fileManager();

        Class<?> compilerCls = Class.forName("com.sun.tools.javac.main.JavaCompiler", true, ctx.classLoader());
        JavacAccess.invoke(JavacAccess.method(compilerCls, "instance", ctx.contextClass()), ctx.rawContext());

        JavaFileManager wrapped = new ForwardingJavaFileManager<>(original) {};
        ctx.replaceFileManager(original, wrapped);

        assertSame(wrapped, ctx.fileManager());
        List<JavaFileManager> componentManagers = new ArrayList<>();
        for (Object component : ctx.liveComponents()) {
            JavacAccess.forEachJavacField(component, f -> {
                if (JavaFileManager.class.isAssignableFrom(f.getType())) {
                    Object value = JavacAccess.get(f, component);
                    if (value instanceof JavaFileManager jfm) {
                        componentManagers.add(jfm);
                    }
                }
            });
        }
        assertTrue(componentManagers.contains(wrapped), "Expected live javac component to adopt wrapped file manager");
        assertFalse(componentManagers.contains(original), "Original file manager should have been replaced");
    }

    @Test
    void hookSingletonSupportsLazyFactoryChainingAndLiveInstances() throws Exception {
        JavacContext ctx = JavacContext.of(newTask("--release", "8"));
        MethodHandle contextKey = JavacAccess.method(ctx.contextClass(), "key", Class.class);
        MethodHandle contextGet = JavacAccess.method(ctx.contextClass(), "get", Class.class);
        Object key = JavacAccess.invoke(contextKey, ctx.rawContext(), DummyComponent.class);
        assertNotNull(key);
        MethodHandle ctor = JavacAccess.constructor(DummyComponent.class, Object.class);

        ctx.hookSingleton(DummyComponent.class, key, ctor, obj -> ((DummyComponent) obj).events.add("first"));
        ctx.hookSingleton(DummyComponent.class, key, ctor, obj -> ((DummyComponent) obj).events.add("second"));

        DummyComponent created =
                (DummyComponent) JavacAccess.invoke(contextGet, ctx.rawContext(), DummyComponent.class);
        assertNotNull(created);
        assertSame(ctx.rawContext(), created.context);
        assertEquals(List.of("first", "second"), created.events);

        ctx.hookSingleton(DummyComponent.class, key, ctor, obj -> ((DummyComponent) obj).events.add("third"));
        assertEquals(List.of("first", "second", "third"), created.events);
    }

    @Test
    void patchCachedBooleanFlagsUpdatesLiveJavacComponents() throws Exception {
        JavacContext ctx = JavacContext.of(newTask("--release", "8"));
        for (String clsName : List.of(
                "com.sun.tools.javac.comp.Attr",
                "com.sun.tools.javac.comp.Check",
                "com.sun.tools.javac.comp.Resolve")) {
            Class<?> cls = Class.forName(clsName, true, ctx.classLoader());
            JavacAccess.invoke(JavacAccess.method(cls, "instance", ctx.contextClass()), ctx.rawContext());
        }

        record FieldTarget(Object owner, Field field, boolean initialValue) {}
        List<FieldTarget> matches = new ArrayList<>();
        for (Object component : ctx.liveComponents()) {
            JavacAccess.forEachJavacField(component, f -> {
                if (f.getType() == boolean.class && JavacFeaturePatches.CACHED_FLAGS.containsKey(f.getName())) {
                    matches.add(new FieldTarget(component, f, (Boolean) JavacAccess.get(f, component)));
                }
            });
        }
        assertFalse(matches.isEmpty(), "Expected at least one cached boolean feature flag on live javac components");

        FieldTarget target = matches.get(0);
        boolean flipped = !target.initialValue();
        List<String> logged = new ArrayList<>();
        JabelLogger logger = new JabelLogger(LogLevel.DEBUG, (lvl, msg) -> logged.add(msg));

        JavacFeaturePatches.patchCachedBooleanFlags(ctx, Map.of(target.field().getName(), flipped), logger);

        assertEquals(flipped, JavacAccess.get(target.field(), target.owner()));
        assertTrue(
                logged.stream().anyMatch(msg -> msg.contains(target.field().getName() + "=" + flipped)),
                "Expected DEBUG log entry for patched flag, got: " + logged);
    }

    private static final class DummyComponent {
        final Object context;
        final List<String> events = new ArrayList<>();

        private DummyComponent(Object context) throws Exception {
            this.context = context;
            MethodHandle keyMethod = JavacAccess.method(context.getClass(), "key", Class.class);
            Object key = JavacAccess.invoke(keyMethod, context, DummyComponent.class);
            MethodHandle putMethod = JavacAccess.method(context.getClass(), "put", key.getClass(), Object.class);
            JavacAccess.invoke(putMethod, context, key, this);
        }
    }
}
