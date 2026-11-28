package net.morphismmc.jabel.feature;

import net.morphismmc.jabel.lowering.LanguageFeature;

import java.util.Set;

/**
 * Enables Java 25 flexible constructor bodies (JEP 513).
 */
public final class FlexibleConstructorFeature implements LanguageFeature {

    private static final Set<String> FEATURES = Set.of("FLEXIBLE_CONSTRUCTORS");

    @Override
    public String id() {
        return "flexible-constructors";
    }

    @Override
    public int introducedIn() {
        return 25;
    }

    @Override
    public int order() {
        return 30;
    }

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }
}
