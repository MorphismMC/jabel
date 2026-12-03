package net.morphismmc.jabel.feature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.morphismmc.jabel.feature.pattern.PatternMatchingFeature;
import net.morphismmc.jabel.feature.record.RecordFeature;
import net.morphismmc.jabel.lowering.BytecodeLowerer;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The built-in {@link LanguageFeature} modules bundled with {@code jabel}.
 */
public final class BuiltInFeatures {

    /**
     * The built-in feature modules (independent of visitor chaining order).
     */
    @Unmodifiable
    public static final List<LanguageFeature> ALL = List.of(
            new FrontendSyntaxFeature(),
            new PrivateInterfaceMethodFeature(),
            new RecordFeature(),
            new SealedTypeFeature(),
            new PatternMatchingFeature(),
            new CompactMainFeature());

    private static final Set<String> FEATURE_NAMES;
    private static final Set<String> PHANTOM_SYMBOLS;
    private static final List<BytecodeLowerer> LOWERERS;

    static {
        Set<String> names = new LinkedHashSet<>();
        Set<String> phantoms = new LinkedHashSet<>();
        List<BytecodeLowerer> lowerers = new ArrayList<>();
        for (LanguageFeature feature : ALL) {
            names.addAll(feature.featureNames());
            phantoms.addAll(feature.phantomSymbols());
            BytecodeLowerer lowerer = feature.lowerer();
            if (lowerer != null) {
                lowerers.add(lowerer);
            }
        }
        FEATURE_NAMES = Collections.unmodifiableSet(names);
        PHANTOM_SYMBOLS = Collections.unmodifiableSet(phantoms);
        LOWERERS = List.copyOf(lowerers);
    }

    private BuiltInFeatures() {}

    @Contract(pure = true)
    @Unmodifiable
    public static Set<String> featureNames() {
        return FEATURE_NAMES;
    }

    @Contract(pure = true)
    @Unmodifiable
    public static Set<String> phantomSymbols() {
        return PHANTOM_SYMBOLS;
    }

    @Contract(pure = true)
    @Unmodifiable
    public static List<BytecodeLowerer> lowerers() {
        return LOWERERS;
    }
}
