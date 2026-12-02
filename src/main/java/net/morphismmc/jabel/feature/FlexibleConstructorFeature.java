package net.morphismmc.jabel.feature;

import java.util.Set;
import net.morphismmc.jabel.lowering.LanguageFeature;

/**
 * Enables Java 25 flexible constructor bodies (JEP 513).
 */
final class FlexibleConstructorFeature implements LanguageFeature {

    private static final Set<String> FEATURES = Set.of("FLEXIBLE_CONSTRUCTORS");

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }
}
