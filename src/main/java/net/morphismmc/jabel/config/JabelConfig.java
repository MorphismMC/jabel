package net.morphismmc.jabel.config;

import java.util.Locale;
import org.jetbrains.annotations.Contract;

/**
 * Immutable configuration parsed from {@code -Xplugin:jabel ...} arguments.
 */
public record JabelConfig(boolean keepSealedMetadata, boolean debug) {

    @Contract(pure = true)
    public static JabelConfig parse(String... args) {
        boolean keepSealedMetadata = false;
        boolean debug = false;

        for (String raw : args) {
            if (raw.isBlank()) {
                continue;
            }

            String arg = raw.trim();
            int eq = arg.indexOf('=');
            String key = eq < 0 ? arg : arg.substring(0, eq).trim();
            boolean enabled =
                    eq < 0 || parseStrictBoolean(arg, arg.substring(eq + 1).trim());

            switch (key) {
                case "keep-sealed-metadata" -> keepSealedMetadata = enabled;
                case "debug" -> debug = enabled;
                default -> throw new IllegalArgumentException("Unknown Jabel option: '" + arg + "'");
            }
        }
        return new JabelConfig(keepSealedMetadata, debug);
    }

    private static boolean parseStrictBoolean(String fullArg, String rawValue) {
        return switch (rawValue.toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Invalid boolean value in Jabel option: '" + fullArg + "'");
        };
    }
}
