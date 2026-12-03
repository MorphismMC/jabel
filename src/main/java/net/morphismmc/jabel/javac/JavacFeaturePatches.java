package net.morphismmc.jabel.javac;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.morphismmc.jabel.javac.JavacInternals.FeatureHandle;
import net.morphismmc.jabel.log.JabelLogger;

/**
 * Per-compilation patches over {@code com.sun.tools.javac.*} singletons and cached feature flags
 * ({@code allowXxx} fields, {@code TransPatterns.target}, and {@code Symtab.noModule} exports).
 */
final class JavacFeaturePatches {

    record CachedFlag(String feature, boolean value) {}

    static final Map<String, CachedFlag> CACHED_FLAGS = Map.ofEntries(
            Map.entry("allowRecords", new CachedFlag("RECORDS", true)),
            Map.entry("allowSealed", new CachedFlag("SEALED_CLASSES", true)),
            Map.entry("allowSealedTypes", new CachedFlag("SEALED_CLASSES", true)),
            Map.entry("allowPatternSwitch", new CachedFlag("PATTERN_SWITCH", true)),
            Map.entry(
                    "allowUnconditionalPatternsInstanceOf",
                    new CachedFlag("UNCONDITIONAL_PATTERN_IN_INSTANCEOF", true)),
            Map.entry("allowReifiableTypesInInstanceof", new CachedFlag("REIFIABLE_TYPES_INSTANCEOF", true)),
            Map.entry("allowLocalVariableTypeInference", new CachedFlag("LOCAL_VARIABLE_TYPE_INFERENCE", true)),
            Map.entry("allowYieldStatement", new CachedFlag("SWITCH_EXPRESSION", true)),
            Map.entry("allowPrivateMembersInPermitsClause", new CachedFlag("PRIVATE_MEMBERS_IN_PERMITS_CLAUSE", true)),
            Map.entry("allowDeprecationOnImport", new CachedFlag("DEPRECATION_ON_IMPORT", false)));

    private JavacFeaturePatches() {}

    static void apply(
            JavacInternals javac, Set<String> unlockedFeatures, Set<String> phantomOnlyPackages, JabelLogger logger) {
        Map<String, FeatureHandle> features = javac.features();
        if (unlockedFeatures.contains("IMPLICIT_CLASSES") && features.containsKey("IMPLICIT_CLASSES")) {
            javac.hookNoModuleExports(javaBaseExportedPackages(phantomOnlyPackages), logger);
        }
        if (unlockedFeatures.contains("PRIMITIVE_PATTERNS") && features.containsKey("PRIMITIVE_PATTERNS")) {
            javac.hookTransPatternsMinTarget("JDK1_23", logger);
        }
        Map<String, Boolean> flagValues = new HashMap<>();
        CACHED_FLAGS.forEach((fieldName, flag) -> {
            if (unlockedFeatures.contains(flag.feature())) {
                flagValues.put(fieldName, flag.value());
            }
        });
        javac.patchCachedBooleanFlags(flagValues, logger);
    }

    /**
     * The exported {@code java.base} packages, minus packages that exist solely due to phantom symbol injection.
     */
    private static List<String> javaBaseExportedPackages(Set<String> phantomOnlyPackages) {
        List<String> packages = new ArrayList<>();
        ModuleLayer.boot().findModule("java.base").ifPresent(module -> {
            for (String pkg : module.getPackages()) {
                if (module.isExported(pkg) && !phantomOnlyPackages.contains(pkg)) {
                    packages.add(pkg);
                }
            }
        });
        return packages;
    }
}
