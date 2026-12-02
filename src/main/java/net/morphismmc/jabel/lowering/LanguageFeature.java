package net.morphismmc.jabel.lowering;

import java.util.Collections;
import java.util.Set;
import net.morphismmc.jabel.JabelConfig;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassVisitor;

/**
 * Defines a language feature lowered or enabled by {@code jabel}.
 */
public interface LanguageFeature {

    /**
     * Exact {@code com.sun.tools.javac.code.Source$Feature} enum constant names to unlock in javac.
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
     * Fast predicate indicating whether the scanned class requires bytecode transformation by this module.
     */
    @Contract(pure = true)
    default boolean needsTransformation(ClassMetadata metadata, JabelConfig config) {
        return false;
    }

    /**
     * Creates an ASM {@link ClassVisitor} for bytecode lowering, or {@code null} for frontend-only modules.
     */
    default @Nullable ClassVisitor createVisitor(
            ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        return null;
    }
}
