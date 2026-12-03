package net.morphismmc.jabel.feature;

import java.util.Collections;
import java.util.Set;
import net.morphismmc.jabel.lowering.BytecodeLowerer;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.Nullable;

/**
 * Defines a language feature enabled and/or lowered by {@code jabel}.
 */
public interface LanguageFeature {

    /**
     * Exact {@code Source.Feature} enum constant names to unlock in javac.
     */
    @Contract(pure = true)
    @Unmodifiable
    default Set<String> featureNames() {
        return Collections.emptySet();
    }

    /**
     * Binary class names (dot-separated, e.g. {@code "java.lang.Record"}) exposed as phantom symbols
     * to javac internals under {@code --release 8} while disallowed in user source code.
     */
    @Contract(pure = true)
    @Unmodifiable
    default Set<String> phantomSymbols() {
        return Collections.emptySet();
    }

    /**
     * Pure ASM bytecode lowerer for this feature, or {@code null} for frontend-only features.
     */
    @Contract(pure = true)
    default @Nullable BytecodeLowerer lowerer() {
        return null;
    }
}
