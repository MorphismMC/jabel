package net.morphismmc.jabel.log;

import java.lang.invoke.MethodHandle;
import net.morphismmc.jabel.javac.JavacAccess;
import net.morphismmc.jabel.javac.JavacContext;
import org.jspecify.annotations.Nullable;

/**
 * {@link JabelLogger.Sink} backed by {@code com.sun.tools.javac.util.Log}: routes {@code ERROR}
 * and {@code WARN} to structured {@code JCDiagnostic} reports and {@code INFO}/{@code DEBUG}/{@code TRACE}
 * to {@code WriterKind.NOTICE}.
 */
public final class JavacLogSink implements JabelLogger.Sink {

    private static final ClassValue<LogBindings> BINDINGS = new ClassValue<>() {
        @Override
        protected LogBindings computeValue(Class<?> contextClass) {
            return LogBindings.load(contextClass);
        }
    };

    private final JavacContext context;
    private final LogBindings bindings;
    private volatile @Nullable Object cachedLog;

    public JavacLogSink(JavacContext context) {
        this.context = context;
        this.bindings = BINDINGS.get(context.contextClass());
    }

    @Override
    public void emit(LogLevel level, String message) {
        if (message.isEmpty()) {
            return;
        }
        switch (level) {
            case ERROR -> emitDiagnostic(bindings.errorCtor(), bindings.logError(), message);
            case WARN -> emitDiagnostic(bindings.warningCtor(), bindings.logWarning(), message);
            case INFO, DEBUG, TRACE -> emitNotice(message);
            case OFF -> {}
        }
    }

    @SuppressWarnings("EmptyCatch")
    // best-effort diagnostic emission across javac builds
    private void emitDiagnostic(@Nullable MethodHandle diagCtor, @Nullable MethodHandle logMethod, String message) {
        if (diagCtor == null || logMethod == null) {
            return;
        }
        try {
            Object logObj = logInstance();
            if (logObj == null) {
                return;
            }
            Object diag = JavacAccess.invoke(diagCtor, "compiler", "proc.messager", new Object[] {message});
            JavacAccess.invoke(logMethod, logObj, diag);
        } catch (RuntimeException ignored) {
        }
    }

    @SuppressWarnings("EmptyCatch")
    // best-effort notice emission across javac builds
    private void emitNotice(String message) {
        Object noticeKind = bindings.noticeKind();
        MethodHandle printRawLines = bindings.printRawLines();
        if (noticeKind == null || printRawLines == null) {
            return;
        }
        try {
            Object logObj = logInstance();
            if (logObj == null) {
                return;
            }
            JavacAccess.invoke(printRawLines, logObj, noticeKind, message);
            MethodHandle flushKind = bindings.flushKind();
            if (flushKind != null) {
                JavacAccess.invoke(flushKind, logObj, noticeKind);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private @Nullable Object logInstance() {
        MethodHandle logInstanceMethod = bindings.logInstance();
        if (logInstanceMethod == null) {
            return null;
        }
        Object instance = cachedLog;
        if (instance == null) {
            instance = JavacAccess.invoke(logInstanceMethod, context.rawContext());
            cachedLog = instance;
        }
        return instance;
    }

    private record LogBindings(
            @Nullable MethodHandle logInstance,
            @Nullable MethodHandle errorCtor,
            @Nullable MethodHandle logError,
            @Nullable MethodHandle warningCtor,
            @Nullable MethodHandle logWarning,
            @Nullable Object noticeKind,
            @Nullable MethodHandle printRawLines,
            @Nullable MethodHandle flushKind) {

        private static final LogBindings UNAVAILABLE = new LogBindings(null, null, null, null, null, null, null, null);

        @SuppressWarnings("EmptyCatch") // partial log bindings degrade gracefully across javac builds
        static LogBindings load(Class<?> contextClass) {
            ClassLoader loader = contextClass.getClassLoader();
            Class<?> logCls;
            MethodHandle logInstance;
            try {
                logCls = Class.forName("com.sun.tools.javac.util.Log", true, loader);
                logInstance = JavacAccess.method(logCls, "instance", contextClass);
            } catch (ReflectiveOperationException | LinkageError e) {
                return UNAVAILABLE;
            }

            MethodHandle errorCtor = null;
            MethodHandle logError = null;
            try {
                Class<?> errorCls = Class.forName("com.sun.tools.javac.util.JCDiagnostic$Error", true, loader);
                errorCtor = JavacAccess.constructor(errorCls, String.class, String.class, Object[].class);
                logError = JavacAccess.method(logCls, "error", errorCls);
            } catch (ReflectiveOperationException | LinkageError ignored) {
            }

            MethodHandle warningCtor = null;
            MethodHandle logWarning = null;
            try {
                Class<?> warnCls = Class.forName("com.sun.tools.javac.util.JCDiagnostic$Warning", true, loader);
                warningCtor = JavacAccess.constructor(warnCls, String.class, String.class, Object[].class);
                logWarning = JavacAccess.method(logCls, "warning", warnCls);
            } catch (ReflectiveOperationException | LinkageError ignored) {
            }

            Object noticeKind = null;
            MethodHandle printRawLines = null;
            MethodHandle flushKind = null;
            try {
                Class<?> kindCls = Class.forName("com.sun.tools.javac.util.Log$WriterKind", true, loader);
                noticeKind = JavacAccess.invoke(JavacAccess.getter(kindCls, "NOTICE"));
                printRawLines = JavacAccess.method(logCls, "printRawLines", kindCls, String.class);
                try {
                    flushKind = JavacAccess.method(logCls, "flush", kindCls);
                } catch (ReflectiveOperationException | LinkageError ignored) {
                }
            } catch (ReflectiveOperationException | LinkageError ignored) {
            }

            return new LogBindings(
                    logInstance, errorCtor, logError, warningCtor, logWarning, noticeKind, printRawLines, flushKind);
        }
    }
}
