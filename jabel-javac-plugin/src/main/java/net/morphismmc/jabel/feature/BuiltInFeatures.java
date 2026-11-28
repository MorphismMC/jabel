package net.morphismmc.jabel.feature;

import net.morphismmc.jabel.lowering.LanguageFeature;

import java.util.List;

/**
 * Returns the built-in {@link LanguageFeature} lowering rules bundled with {@code jabel-javac-plugin}.
 */
public final class BuiltInFeatures {

    private static final List<LanguageFeature> ALL = List.of(
            new ModernSyntaxFeature(),
            new PrivateInterfaceMethodFeature(),
            new RecordFeature(),
            new SealedFeature(),
            new SwitchPatternFeature(),
            new PrimitivePatternFeature(),
            new UnnamedVariableFeature(),
            new FlexibleConstructorFeature(),
            new CompactMainFeature()
    );

    private BuiltInFeatures() {
    }

    public static List<LanguageFeature> all() {
        return ALL;
    }
}
