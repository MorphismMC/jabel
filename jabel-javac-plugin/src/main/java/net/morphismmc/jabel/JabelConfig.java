package net.morphismmc.jabel;

import net.morphismmc.jabel.lowering.LanguageFeature;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable configuration parsed from {@code -Xplugin:jabel ...} arguments.
 */
public record JabelConfig(int targetRelease, Set<String> disabledFeatures, boolean keepSealedMetadata, boolean debug) {

    public JabelConfig(int targetRelease, Set<String> disabledFeatures, boolean keepSealedMetadata, boolean debug) {
        if (targetRelease < 8) {
            throw new IllegalArgumentException("Unsupported targetRelease: " + targetRelease);
        }
        this.targetRelease = targetRelease;
        this.disabledFeatures = Collections.unmodifiableSet(new LinkedHashSet<>(Objects.requireNonNull(disabledFeatures)));
        this.keepSealedMetadata = keepSealedMetadata;
        this.debug = debug;
    }

    public static JabelConfig defaults() {
        return new JabelConfig(8, Collections.emptySet(), false, false);
    }

    public static JabelConfig parse(String... args) {
        int targetRelease = 8;
        Set<String> disabled = new LinkedHashSet<>();
        boolean keepSealedMetadata = false;
        boolean debug = false;

        if (args != null) {
            for (String rawArg : args) {
                if (rawArg == null) {
                    continue;
                }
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
                } else if (arg.startsWith("disable=")) {
                    String value = arg.substring("disable=".length());
                    Arrays.stream(value.split(","))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .forEach(disabled::add);
                } else if (arg.startsWith("target=")) {
                    targetRelease = Integer.parseInt(arg.substring("target=".length()).trim());
                } else {
                    throw new IllegalArgumentException("Unknown Jabel plugin option: '" + arg + "'");
                }
            }
        }
        return new JabelConfig(targetRelease, disabled, keepSealedMetadata, debug);
    }

    public boolean isFeatureEnabled(LanguageFeature feature) {
        return !disabledFeatures.contains(feature.id()) && targetRelease >= feature.minTarget();
    }
}
