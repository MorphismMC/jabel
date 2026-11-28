package net.morphismmc.jabel.feature;

import net.morphismmc.jabel.lowering.LanguageFeature;

import java.util.Set;

/**
 * Enables Java 22 unnamed variables and patterns ({@code _}, JEP 456).
 */
public final class UnnamedVariableFeature implements LanguageFeature {

    private static final Set<String> FEATURES = Set.of("UNNAMED_VARIABLES");

    @Override
    public String id() {
        return "unnamed-variables";
    }

    @Override
    public int introducedIn() {
        return 22;
    }

    @Override
    public int order() {
        return 20;
    }

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }
}
