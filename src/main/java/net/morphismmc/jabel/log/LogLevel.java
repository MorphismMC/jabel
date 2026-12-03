package net.morphismmc.jabel.log;

import java.util.Locale;
import org.jetbrains.annotations.Contract;

/**
 * Severity threshold controlling Jabel's per-compilation logger output.
 */
public enum LogLevel {
    OFF(0),
    ERROR(1),
    WARN(2),
    INFO(3),
    DEBUG(4),
    TRACE(5);

    /** Default log level when neither {@code -Xplugin:jabel log=...} nor {@code -Djabel.log=...} is specified. */
    public static final LogLevel DEFAULT = WARN;

    private final int priority;

    LogLevel(int priority) {
        this.priority = priority;
    }

    /**
     * Returns {@code true} if messages at {@code messageLevel} should be emitted under this threshold.
     */
    @Contract(pure = true)
    public boolean isEnabled(LogLevel messageLevel) {
        return messageLevel != OFF && this.priority >= messageLevel.priority;
    }

    /**
     * Parses a case-insensitive log level name ({@code off}, {@code error}, {@code warn},
     * {@code info}, {@code debug}, {@code trace}).
     */
    @Contract(pure = true)
    public static LogLevel parse(String raw) {
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "OFF" -> OFF;
            case "ERROR" -> ERROR;
            case "WARN" -> WARN;
            case "INFO" -> INFO;
            case "DEBUG" -> DEBUG;
            case "TRACE" -> TRACE;
            default ->
                throw new IllegalArgumentException("Invalid Jabel log level: '" + raw
                        + "' (expected one of: off, error, warn, info, debug, trace)");
        };
    }
}
