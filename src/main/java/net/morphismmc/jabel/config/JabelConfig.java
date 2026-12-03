package net.morphismmc.jabel.config;

import java.util.Locale;
import java.util.Objects;
import net.morphismmc.jabel.log.LogLevel;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;

/**
 * Immutable configuration parsed from {@code -Xplugin:jabel ...} arguments
 * with optional {@code -Djabel.log=<level>} system property fallback.
 */
public record JabelConfig(boolean keepSealedMetadata, LogLevel logLevel) {

    public static final String LOG_LEVEL_PROPERTY = "jabel.log";

    public JabelConfig {
        Objects.requireNonNull(logLevel, "logLevel");
    }

    public static JabelConfig parse(String... args) {
        return parseWithDefault(System.getProperty(LOG_LEVEL_PROPERTY), args);
    }

    @Contract(pure = true)
    static JabelConfig parseWithDefault(@Nullable String defaultLogLevelProperty, String... args) {
        boolean keepSealedMetadata = false;
        LogLevel explicitLogLevel = null;

        for (String raw : args) {
            if (raw.isBlank()) {
                continue;
            }

            String arg = raw.trim();
            int eq = arg.indexOf('=');
            String key = eq < 0 ? arg : arg.substring(0, eq).trim();

            switch (key) {
                case "keep-sealed-metadata" ->
                    keepSealedMetadata = eq < 0
                            || parseStrictBoolean(arg, arg.substring(eq + 1).trim());
                case "log" -> {
                    if (eq < 0) {
                        throw new IllegalArgumentException("Missing log level in Jabel option: '" + arg + "'");
                    }
                    String rawLevel = arg.substring(eq + 1).trim();
                    if (rawLevel.isEmpty()) {
                        throw new IllegalArgumentException("Missing log level in Jabel option: '" + arg + "'");
                    }
                    explicitLogLevel = LogLevel.parse(rawLevel);
                }
                default -> throw new IllegalArgumentException("Unknown Jabel option: '" + arg + "'");
            }
        }

        LogLevel effectiveLogLevel;
        if (explicitLogLevel != null) {
            effectiveLogLevel = explicitLogLevel;
        } else if (defaultLogLevelProperty != null && !defaultLogLevelProperty.isBlank()) {
            try {
                effectiveLogLevel = LogLevel.parse(defaultLogLevelProperty);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Invalid system property '" + LOG_LEVEL_PROPERTY + "': " + e.getMessage(), e);
            }
        } else {
            effectiveLogLevel = LogLevel.DEFAULT;
        }
        return new JabelConfig(keepSealedMetadata, effectiveLogLevel);
    }

    private static boolean parseStrictBoolean(String fullArg, String rawValue) {
        return switch (rawValue.toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Invalid boolean value in Jabel option: '" + fullArg + "'");
        };
    }
}
