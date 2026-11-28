package net.morphismmc.jabel.lowering;

import net.morphismmc.jabel.JabelConfig;
import org.objectweb.asm.ClassVisitor;

import java.util.Collections;
import java.util.Set;

/**
 * Defines a language feature lowered or enabled by {@code jabel-javac-plugin}.
 */
public interface LanguageFeature {

    /**
     * Unique module identifier used for CLI/DSL configuration (e.g. {@code "records"}, {@code "switch-patterns"}).
     */
    String id();

    /**
     * Java feature release version in which this language feature was finalized.
     */
    int introducedIn();

    /**
     * Minimum supported lowering target version (defaults to Java 8).
     */
    default int minTarget() {
        return 8;
    }

    /**
     * Topological ordering priority for the ASM {@link ClassVisitor} chain (smaller runs earlier/outermost).
     */
    default int order() {
        return 500;
    }

    /**
     * Exact {@code com.sun.tools.javac.code.Source$Feature} enum constant names to unlock in javac.
     */
    default Set<String> featureNames() {
        return Collections.emptySet();
    }

    /**
     * Binary class names (dot-separated, e.g. {@code "java.lang.Record"}) exposed as phantom symbols
     * to javac internals under {@code --release 8} while disallowed in user source code.
     */
    default Set<String> phantomSymbols() {
        return Collections.emptySet();
    }

    /**
     * Fast predicate indicating whether the scanned class requires bytecode transformation by this module.
     */
    default boolean needsTransformation(ClassMetadata metadata, JabelConfig config) {
        return false;
    }

    /**
     * Creates an ASM {@link ClassVisitor} for bytecode lowering, or {@code null} for frontend-only modules.
     */
    default ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        return null;
    }
}
