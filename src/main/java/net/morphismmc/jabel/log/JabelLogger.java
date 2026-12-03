package net.morphismmc.jabel.log;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;

/**
 * Zero-dependency, per-compilation logger supporting SLF4J-style {@code {}} placeholders,
 * lazy {@link Supplier} messages, and level-aware {@link Throwable} formatting.
 */
public final class JabelLogger {

    private static final String PREFIX = "[jabel] ";
    private static final JabelLogger NOOP = new JabelLogger(LogLevel.OFF, (lvl, msg) -> {});

    /**
     * Output target for formatted {@link JabelLogger} messages.
     */
    @FunctionalInterface
    public interface Sink {
        void emit(LogLevel level, String message);
    }

    private final LogLevel level;
    private final Sink sink;

    public JabelLogger(LogLevel level, Sink sink) {
        this.level = Objects.requireNonNull(level, "level");
        this.sink = Objects.requireNonNull(sink, "sink");
    }

    @Contract(pure = true)
    public static JabelLogger noop() {
        return NOOP;
    }

    @Contract(pure = true)
    public LogLevel level() {
        return level;
    }

    @Contract(pure = true)
    public boolean isEnabled(LogLevel messageLevel) {
        return level.isEnabled(messageLevel);
    }

    public void log(LogLevel messageLevel, String pattern, @Nullable Object... args) {
        if (!isEnabled(messageLevel)) {
            return;
        }
        if (args.length == 0) {
            emit(messageLevel, pattern, null);
            return;
        }
        FormattedMessage formatted = format(pattern, args);
        emit(messageLevel, formatted.message(), formatted.throwable());
    }

    public void log(LogLevel messageLevel, Supplier<String> messageSupplier) {
        if (isEnabled(messageLevel)) {
            emit(messageLevel, Objects.requireNonNull(messageSupplier.get(), "messageSupplier.get()"), null);
        }
    }

    public void error(String pattern, @Nullable Object... args) {
        log(LogLevel.ERROR, pattern, args);
    }

    public void warn(String pattern, @Nullable Object... args) {
        log(LogLevel.WARN, pattern, args);
    }

    public void info(String pattern, @Nullable Object... args) {
        log(LogLevel.INFO, pattern, args);
    }

    public void debug(String pattern, @Nullable Object... args) {
        log(LogLevel.DEBUG, pattern, args);
    }

    public void trace(String pattern, @Nullable Object... args) {
        log(LogLevel.TRACE, pattern, args);
    }

    private void emit(LogLevel messageLevel, String body, @Nullable Throwable throwable) {
        if (body.isEmpty() && throwable == null) {
            return;
        }
        StringBuilder out = new StringBuilder(PREFIX.length() + body.length() + 12);
        out.append(PREFIX);
        if (messageLevel != LogLevel.ERROR && messageLevel != LogLevel.WARN) {
            out.append('[').append(messageLevel.name()).append("] ");
        }
        out.append(body);
        if (throwable != null) {
            if (isEnabled(LogLevel.DEBUG)) {
                out.append('\n').append(renderStackTrace(throwable));
            } else {
                out.append(" (").append(throwable).append(')');
            }
        }
        sink.emit(messageLevel, out.toString());
    }

    private static String renderStackTrace(Throwable throwable) {
        StringWriter sw = new StringWriter();
        try (PrintWriter pw = new PrintWriter(sw)) {
            throwable.printStackTrace(pw);
        }
        return sw.toString().replace("\r\n", "\n").stripTrailing();
    }

    record FormattedMessage(String message, @Nullable Throwable throwable) {}

    static FormattedMessage format(String pattern, @Nullable Object[] args) {
        if (args.length == 0) {
            return new FormattedMessage(pattern, null);
        }
        if (!pattern.contains("{}")) {
            Object last = args[args.length - 1];
            return new FormattedMessage(pattern, last instanceof Throwable t ? t : null);
        }

        StringBuilder sb = new StringBuilder(pattern.length() + 32);
        int cursor = 0;
        int argIndex = 0;
        int len = pattern.length();

        while (cursor < len) {
            int delim = pattern.indexOf("{}", cursor);
            if (delim < 0 || argIndex >= args.length) {
                sb.append(pattern, cursor, len);
                break;
            }
            int backslashes = countPrecedingBackslashes(pattern, delim);
            sb.append(pattern, cursor, delim - backslashes);
            sb.append("\\".repeat(backslashes / 2));
            if ((backslashes & 1) == 1) {
                sb.append("{}");
            } else {
                appendArg(sb, args[argIndex++]);
            }
            cursor = delim + 2;
        }

        Throwable trailing = null;
        if (argIndex < args.length) {
            Object last = args[args.length - 1];
            if (last instanceof Throwable t) {
                trailing = t;
            }
        }
        return new FormattedMessage(sb.toString(), trailing);
    }

    private static int countPrecedingBackslashes(String pattern, int delimIndex) {
        int count = 0;
        for (int i = delimIndex - 1; i >= 0 && pattern.charAt(i) == '\\'; i--) {
            count++;
        }
        return count;
    }

    private static void appendArg(StringBuilder sb, @Nullable Object arg) {
        if (arg == null) {
            sb.append("null");
            return;
        }
        if (!arg.getClass().isArray()) {
            sb.append(arg);
            return;
        }
        if (arg instanceof Object[] arr) {
            sb.append(Arrays.deepToString(arr));
        } else if (arg instanceof boolean[] arr) {
            sb.append(Arrays.toString(arr));
        } else if (arg instanceof byte[] arr) {
            sb.append(Arrays.toString(arr));
        } else if (arg instanceof short[] arr) {
            sb.append(Arrays.toString(arr));
        } else if (arg instanceof char[] arr) {
            sb.append(Arrays.toString(arr));
        } else if (arg instanceof int[] arr) {
            sb.append(Arrays.toString(arr));
        } else if (arg instanceof long[] arr) {
            sb.append(Arrays.toString(arr));
        } else if (arg instanceof float[] arr) {
            sb.append(Arrays.toString(arr));
        } else if (arg instanceof double[] arr) {
            sb.append(Arrays.toString(arr));
        } else {
            sb.append(arg);
        }
    }
}
