package net.morphismmc.jabel.feature;

import java.util.Set;
import net.morphismmc.jabel.lowering.LanguageFeature;

/**
 * Pure frontend syntax features (Java 9–21) that javac already lowers natively to valid Java 8 bytecode
 * when {@code --release 8} is active (e.g. {@code var}, switch expressions, text blocks,
 * {@code instanceof} pattern matching, diamond anonymous classes, effectively final try-with-resources,
 * {@code @SafeVarargs} on private methods, {@code DEPRECATION_ON_IMPORT} suppression, and local enums / static inner members).
 */
final class ModernSyntaxFeature implements LanguageFeature {

    private static final Set<String> FEATURES = Set.of(
            "EFFECTIVELY_FINAL_VARIABLES_IN_TRY_WITH_RESOURCES",
            "DEPRECATION_ON_IMPORT",
            "PRIVATE_SAFE_VARARGS",
            "DIAMOND_WITH_ANONYMOUS_CLASS_CREATION",
            "LOCAL_VARIABLE_TYPE_INFERENCE",
            "VAR_SYNTAX_IMPLICIT_LAMBDAS",
            "SWITCH_MULTIPLE_CASE_LABELS",
            "SWITCH_RULE",
            "SWITCH_EXPRESSION",
            "NO_TARGET_ANNOTATION_APPLICABILITY",
            "TEXT_BLOCKS",
            "PATTERN_MATCHING_IN_INSTANCEOF",
            "REIFIABLE_TYPES_INSTANCEOF",
            "UNCONDITIONAL_PATTERN_IN_INSTANCEOF",
            "REDUNDANT_STRICTFP");

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }
}
