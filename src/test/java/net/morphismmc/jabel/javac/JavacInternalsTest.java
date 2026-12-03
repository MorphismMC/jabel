package net.morphismmc.jabel.javac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.util.JavacTask;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import net.morphismmc.jabel.InMemoryCompilerHarness;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.LogLevel;
import org.junit.jupiter.api.Test;

class JavacInternalsTest {

    @Test
    void featureTableIsCachedPerCompilerClassLoaderAndRefCountsLeases() {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        var fm1 = compiler.getStandardFileManager(diags, Locale.ROOT, StandardCharsets.UTF_8);
        var fm2 = compiler.getStandardFileManager(diags, Locale.ROOT, StandardCharsets.UTF_8);
        JavacTask task1 = (JavacTask) compiler.getTask(null, fm1, diags, List.of("--release", "8"), null, List.of());
        JavacTask task2 = (JavacTask) compiler.getTask(null, fm2, diags, List.of("--release", "8"), null, List.of());

        JavacInternals s1 = JavacInternals.of(task1);
        JavacInternals s2 = JavacInternals.of(task2);
        assertSame(s1.features(), s2.features(), "Sessions on the same compiler ClassLoader must share feature map");
        assertEquals("JDK1_8", s1.targetName());

        JavacInternals.FeatureHandle records = s1.features().get("RECORDS");
        assertNotNull(records);
        String originalMinLevel = records.minLevel();
        assertEquals("JDK16", originalMinLevel);

        SourceFeatures.Lease lease1 = SourceFeatures.unlock(s1.features(), Set.of("RECORDS"));
        assertEquals("JDK8", records.minLevel());

        SourceFeatures.Lease lease2 = SourceFeatures.unlock(s2.features(), Set.of("RECORDS"));
        assertEquals("JDK8", records.minLevel());

        lease1.close();
        lease1.close(); // idempotent close must not double-decrement refCount
        assertEquals("JDK8", records.minLevel(), "Feature must remain unlocked while second lease is active");

        lease2.close();
        assertEquals(originalMinLevel, records.minLevel(), "Feature minLevel must restore when last lease closes");
    }

    @Test
    void compilationRestoresFeatureLevelsAfterBothSuccessAndFailure() {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        var fm = compiler.getStandardFileManager(diags, Locale.ROOT, StandardCharsets.UTF_8);
        JavacTask probeTask = (JavacTask) compiler.getTask(null, fm, diags, List.of("--release", "8"), null, List.of());
        JavacInternals.FeatureHandle records =
                JavacInternals.of(probeTask).features().get("RECORDS");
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
    void logSinkRoutesDiagnosticsAndNoticeWriter() {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        StringWriter noticeOut = new StringWriter();
        var fm = compiler.getStandardFileManager(diags, Locale.ROOT, StandardCharsets.UTF_8);
        JavacTask task = (JavacTask) compiler.getTask(noticeOut, fm, diags, List.of("--release", "8"), null, List.of());

        JabelLogger logger =
                new JabelLogger(LogLevel.TRACE, JavacInternals.of(task).createLogSink());
        logger.error("err-msg");
        logger.warn("warn-msg");
        logger.info("info-msg");
        logger.debug("debug-msg");
        logger.trace("trace-msg");

        List<Diagnostic<? extends JavaFileObject>> emitted = diags.getDiagnostics();
        assertTrue(
                emitted.stream()
                        .anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR
                                && d.getMessage(Locale.ROOT).contains("[jabel] err-msg")),
                "Expected ERROR diagnostic, got: " + emitted);
        assertTrue(
                emitted.stream()
                        .anyMatch(d -> d.getKind() == Diagnostic.Kind.WARNING
                                && d.getMessage(Locale.ROOT).contains("[jabel] warn-msg")),
                "Expected WARNING diagnostic, got: " + emitted);
        assertFalse(
                emitted.stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.NOTE),
                "INFO/DEBUG/TRACE must route to NOTICE stream rather than NOTE diagnostics");

        String out = noticeOut.toString();
        assertTrue(out.contains("[jabel] [INFO] info-msg"), "Missing INFO notice:\n" + out);
        assertTrue(out.contains("[jabel] [DEBUG] debug-msg"), "Missing DEBUG notice:\n" + out);
        assertTrue(out.contains("[jabel] [TRACE] trace-msg"), "Missing TRACE notice:\n" + out);
    }
}
