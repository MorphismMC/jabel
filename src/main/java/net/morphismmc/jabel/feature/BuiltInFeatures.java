package net.morphismmc.jabel.feature;

import java.util.List;
import net.morphismmc.jabel.lowering.LanguageFeature;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The built-in {@link LanguageFeature} lowering rules bundled with {@code jabel}.
 */
public final class BuiltInFeatures {

    /**
     * The built-in lowering rules. List order is the {@link org.objectweb.asm.ClassVisitor}
     * chain order (first = outermost): {@code SwitchPatternFeature} must stay before
     * {@code PrimitivePatternFeature} — they share {@code usesSwitchBootstrapsIndy}
     * handling and primitive {@code switch} labels need both.
     */
    @Unmodifiable
    public static final List<LanguageFeature> ALL = List.of(
            new ModernSyntaxFeature(),
            new PrivateInterfaceMethodFeature(),
            new RecordFeature(),
            new SealedFeature(),
            new SwitchPatternFeature(),
            new PrimitivePatternFeature(),
            new UnnamedVariableFeature(),
            new FlexibleConstructorFeature(),
            new CompactMainFeature());

    private BuiltInFeatures() {}
}
