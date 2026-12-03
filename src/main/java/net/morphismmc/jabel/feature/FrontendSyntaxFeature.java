package net.morphismmc.jabel.feature;

import java.util.Set;

/**
 * Pure frontend syntax features (Java 9–25) that javac already lowers natively to valid Java 8 bytecode
 * when {@code --release 8} is active.
 */
final class FrontendSyntaxFeature implements LanguageFeature {

    private static final Set<String> FEATURES = Set.of(
            // Java 9
            "EFFECTIVELY_FINAL_VARIABLES_IN_TRY_WITH_RESOURCES",
            "DEPRECATION_ON_IMPORT",
            "PRIVATE_SAFE_VARARGS",
            "DIAMOND_WITH_ANONYMOUS_CLASS_CREATION",
            // Java 10–11
            "LOCAL_VARIABLE_TYPE_INFERENCE",
            "VAR_SYNTAX_IMPLICIT_LAMBDAS",
            // Java 14–17
            "SWITCH_MULTIPLE_CASE_LABELS",
            "SWITCH_RULE",
            "SWITCH_EXPRESSION",
            "NO_TARGET_ANNOTATION_APPLICABILITY",
            "TEXT_BLOCKS",
            "PATTERN_MATCHING_IN_INSTANCEOF",
            "REIFIABLE_TYPES_INSTANCEOF",
            "UNCONDITIONAL_PATTERN_IN_INSTANCEOF",
            "REDUNDANT_STRICTFP",
            // Java 22 (JEP 456)
            "UNNAMED_VARIABLES",
            // Java 25 (JEP 513)
            "FLEXIBLE_CONSTRUCTORS");

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }
}
