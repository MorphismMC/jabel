package net.morphismmc.jabel;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;

/**
 * Immutable configuration parsed from {@code -Xplugin:jabel ...} arguments.
 */
@ApiStatus.Internal
public record JabelConfig(boolean keepSealedMetadata, boolean debug) {

    @Contract(pure = true)
    @CheckReturnValue
    public static JabelConfig parse(String... args) {
        boolean keepSealedMetadata = false;
        boolean debug = false;

        for (String rawArg : args) {
            String arg = rawArg.trim();
            if (arg.isEmpty()) {
                continue;
            }
            if (arg.equals("keep-sealed-metadata")) {
                keepSealedMetadata = true;
            } else if (arg.startsWith("keep-sealed-metadata=")) {
                keepSealedMetadata = Boolean.parseBoolean(arg.substring("keep-sealed-metadata=".length()));
            } else if (arg.equals("debug")) {
                debug = true;
            } else if (arg.startsWith("debug=")) {
                debug = Boolean.parseBoolean(arg.substring("debug=".length()));
            } else {
                throw new IllegalArgumentException("Unknown Jabel plugin option: '" + arg + "'");
            }
        }
        return new JabelConfig(keepSealedMetadata, debug);
    }
}
