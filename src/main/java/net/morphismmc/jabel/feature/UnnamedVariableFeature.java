package net.morphismmc.jabel.feature;

import java.util.Set;
import net.morphismmc.jabel.lowering.LanguageFeature;

/**
 * Enables Java 22 unnamed variables and patterns ({@code _}, JEP 456).
 */
final class UnnamedVariableFeature implements LanguageFeature {

    private static final Set<String> FEATURES = Set.of("UNNAMED_VARIABLES");

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }
}
