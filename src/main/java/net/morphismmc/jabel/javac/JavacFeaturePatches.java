package net.morphismmc.jabel.javac;

import static net.morphismmc.jabel.javac.JavacInternals.*;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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

    static void apply(JavacInternals javac, Set<String> unlockedFeatures, Set<String> phantomOnlyPackages) {
        Map<String, FeatureHandle> features = javac.features();
        if (unlockedFeatures.contains("IMPLICIT_CLASSES") && features.containsKey("IMPLICIT_CLASSES")) {
            if (!installNoModuleExports(javac, javaBaseExportedPackages(phantomOnlyPackages))) {
                javac.warn("Jabel could not patch implicit java.base exports on this javac build;"
                        + " compact source files may require explicit imports");
            }
        }
        if (unlockedFeatures.contains("PRIMITIVE_PATTERNS") && features.containsKey("PRIMITIVE_PATTERNS")) {
            if (!installTransPatternsMinTarget(javac, "JDK1_23")) {
                javac.warn("Jabel could not raise TransPatterns target on this javac build;"
                        + " primitive pattern switches may fail under --release 8");
            }
        }
        Map<String, Boolean> flagValues = new HashMap<>();
        CACHED_FLAGS.forEach((fieldName, flag) -> {
            if (unlockedFeatures.contains(flag.feature())) {
                flagValues.put(fieldName, flag.value());
            }
        });
        if (!flagValues.isEmpty()) {
            for (Object component : javac.liveComponents()) {
                forEachJavacField(component, f -> {
                    if (f.getType() == boolean.class) {
                        Boolean val = flagValues.get(f.getName());
                        if (val != null) {
                            setField(open(f), component, val);
                        }
                    }
                });
            }
        }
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

    @SuppressWarnings("EnumOrdinal") // Target enum ordinals define javac's version ordering
    private static boolean installTransPatternsMinTarget(JavacInternals javac, String minTargetName) {
        try {
            Class<?> targetCls = javac.loadClass("com.sun.tools.javac.jvm.Target");
            Enum<?> minConst = enumMap(targetCls).get(minTargetName);
            if (minConst == null) {
                return false;
            }
            Field defField = findField(targetCls, "DEFAULT");
            Object defVal = defField != null ? open(defField).get(null) : null;
            Object chosen = defVal instanceof Enum<?> def
                            && def.getDeclaringClass() == minConst.getDeclaringClass()
                            && def.ordinal() >= minConst.ordinal()
                    ? def
                    : minConst;
            Class<?> tpCls = javac.loadClass("com.sun.tools.javac.comp.TransPatterns");
            Field targetField = requireField(tpCls, "target");
            return javac.hookSingleton(tpCls, "transPatternsKey", instance -> setField(targetField, instance, chosen));
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    private static boolean installNoModuleExports(JavacInternals javac, List<String> packages) {
        try {
            Class<?> symtabCls = javac.loadClass("com.sun.tools.javac.code.Symtab");
            return javac.hookSingleton(symtabCls, "symtabKey", symtab -> exportIfNoModule(javac, symtab, packages));
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    @SuppressWarnings({"ReferenceEquality", "unchecked", "EmptyCatch"})
    private static void exportIfNoModule(JavacInternals javac, Object symtab, Collection<String> packages) {
        try {
            Class<?> symtabCls = javac.loadClass("com.sun.tools.javac.code.Symtab");
            Class<?> modSym = javac.loadClass("com.sun.tools.javac.code.Symbol$ModuleSymbol");
            Class<?> pkgSymCls = javac.loadClass("com.sun.tools.javac.code.Symbol$PackageSymbol");
            Class<?> nameCls = javac.loadClass("com.sun.tools.javac.util.Name");
            Class<?> namesCls = javac.loadClass("com.sun.tools.javac.util.Names");
            Class<?> listCls = javac.loadClass("com.sun.tools.javac.util.List");
            Class<?> dirCls = javac.loadClass("com.sun.tools.javac.code.Directive$ExportsDirective");

            Object jb = getField(requireField(symtabCls, "java_base"), symtab);
            Object nm = getField(requireField(symtabCls, "noModule"), symtab);
            Object namesObj = getField(requireField(symtabCls, "names"), symtab);
            if (jb == null || jb != nm || namesObj == null) {
                return;
            }
            Map<Object, Object> modMap = (Map<Object, Object>) getField(requireField(symtabCls, "modules"), symtab);
            Object nmName = getField(requireField(modSym, "name"), nm);
            if (modMap != null && nmName != null) {
                modMap.putIfAbsent(nmName, nm);
            }
            Field readModulesField = requireField(modSym, "readModules");
            Set<Object> existingReads = (Set<Object>) getField(readModulesField, nm);
            Set<Object> mutableReads = existingReads == null ? new HashSet<>() : new HashSet<>(existingReads);
            mutableReads.add(nm);
            setField(readModulesField, nm, mutableReads);

            Field requiresField = requireField(modSym, "requires");
            if (getField(requiresField, nm) == null) {
                setField(requiresField, nm, Objects.requireNonNull(invoke(requireMethod(listCls, "nil"), null)));
            }

            Method fromString = requireMethod(namesCls, "fromString", String.class);
            Method enterPackage = requireMethod(symtabCls, "enterPackage", modSym, nameCls);
            Method complete = requireMethod(pkgSymCls, "complete");
            Method exists = requireMethod(pkgSymCls, "exists");
            Method listFrom = requireMethod(listCls, "from", Iterable.class);
            Constructor<?> exportsCtor = open(dirCls.getDeclaredConstructor(pkgSymCls, listCls));

            List<Object> directives = new ArrayList<>(packages.size());
            for (String pkg : packages) {
                try {
                    Object pkgSym = invoke(enterPackage, symtab, nm, invoke(fromString, namesObj, pkg));
                    if (pkgSym == null) {
                        continue;
                    }
                    try {
                        invoke(complete, pkgSym);
                    } catch (MissingOpensException e) {
                        throw e;
                    } catch (RuntimeException ignored) {
                    }
                    if (Boolean.TRUE.equals(invoke(exists, pkgSym))) {
                        directives.add(newInstance(exportsCtor, pkgSym, null));
                    }
                } catch (MissingOpensException e) {
                    throw e;
                } catch (RuntimeException ignored) {
                }
            }
            setField(requireField(modSym, "exports"), nm, invoke(listFrom, null, directives));
        } catch (ReflectiveOperationException | LinkageError e) {
            javac.warn("Jabel could not patch implicit java.base exports on this javac build;"
                    + " compact source files may require explicit imports");
        }
    }
}
