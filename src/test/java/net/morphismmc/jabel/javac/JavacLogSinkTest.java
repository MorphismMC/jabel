package net.morphismmc.jabel.javac;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.util.JavacTask;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.JavacLogSink;
import net.morphismmc.jabel.log.LogLevel;
import org.junit.jupiter.api.Test;

class JavacLogSinkTest {

    @Test
    void logSinkRoutesDiagnosticsAndNoticeWriter() {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        StringWriter noticeOut = new StringWriter();
        var fm = compiler.getStandardFileManager(diags, Locale.ROOT, StandardCharsets.UTF_8);
        JavacTask task = (JavacTask) compiler.getTask(noticeOut, fm, diags, List.of("--release", "8"), null, List.of());

        JabelLogger logger = new JabelLogger(LogLevel.TRACE, new JavacLogSink(JavacContext.of(task)));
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

    @Test
    void emptyMessagesAndOffLevelEmitNothing() {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        StringWriter noticeOut = new StringWriter();
        var fm = compiler.getStandardFileManager(diags, Locale.ROOT, StandardCharsets.UTF_8);
        JavacTask task = (JavacTask) compiler.getTask(noticeOut, fm, diags, List.of("--release", "8"), null, List.of());

        JavacLogSink sink = new JavacLogSink(JavacContext.of(task));
        sink.emit(LogLevel.ERROR, "");
        sink.emit(LogLevel.WARN, "");
        sink.emit(LogLevel.INFO, "");
        sink.emit(LogLevel.OFF, "ignored");

        JabelLogger offLogger = new JabelLogger(LogLevel.OFF, sink);
        offLogger.error("hidden error");
        offLogger.info("hidden info");

        assertTrue(diags.getDiagnostics().isEmpty(), "Expected no diagnostics, got: " + diags.getDiagnostics());
        assertTrue(noticeOut.toString().isEmpty(), "Expected empty notice stream, got: " + noticeOut);
    }
}
