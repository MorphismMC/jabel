package net.morphismmc.jabel.javac;

import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.morphismmc.jabel.javac.JavacContext.FeatureHandle;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.LogLevel;
import org.jspecify.annotations.Nullable;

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

    private static final ClassValue<BindingResult<TransPatternsBindings>> TRANS_PATTERNS = new ClassValue<>() {
        @Override
        protected BindingResult<TransPatternsBindings> computeValue(Class<?> contextClass) {
            try {
                return BindingResult.ok(TransPatternsBindings.load(contextClass));
            } catch (ReflectiveOperationException | LinkageError e) {
                return BindingResult.failed(e);
            }
        }
    };

    private static final ClassValue<BindingResult<SymtabBindings>> SYMTAB = new ClassValue<>() {
        @Override
        protected BindingResult<SymtabBindings> computeValue(Class<?> contextClass) {
            try {
                return BindingResult.ok(SymtabBindings.load(contextClass));
            } catch (ReflectiveOperationException | LinkageError e) {
                return BindingResult.failed(e);
            }
        }
    };

    private JavacFeaturePatches() {}

    static void apply(
            JavacContext context, Set<String> unlockedFeatures, Set<String> phantomOnlyPackages, JabelLogger logger) {
        Map<String, FeatureHandle> features = context.features();
        if (unlockedFeatures.contains("IMPLICIT_CLASSES") && features.containsKey("IMPLICIT_CLASSES")) {
            hookNoModuleExports(context, javaBaseExportedPackages(phantomOnlyPackages), logger);
        }
        if (unlockedFeatures.contains("PRIMITIVE_PATTERNS") && features.containsKey("PRIMITIVE_PATTERNS")) {
            hookTransPatternsMinTarget(context, "JDK1_23", logger);
        }
        Map<String, Boolean> flagValues = new HashMap<>();
        CACHED_FLAGS.forEach((fieldName, flag) -> {
            if (unlockedFeatures.contains(flag.feature())) {
                flagValues.put(fieldName, flag.value());
            }
        });
        patchCachedBooleanFlags(context, flagValues, logger);
    }

    static void patchCachedBooleanFlags(JavacContext context, Map<String, Boolean> flagValues, JabelLogger logger) {
        if (flagValues.isEmpty()) {
            return;
        }
        boolean debugEnabled = logger.isEnabled(LogLevel.DEBUG);
        List<String> patchedFlags = debugEnabled ? new ArrayList<>() : List.of();
        for (Object component : context.liveComponents()) {
            JavacAccess.forEachJavacField(component, f -> {
                if (f.getType() == boolean.class) {
                    Boolean val = flagValues.get(f.getName());
                    if (val != null) {
                        JavacAccess.set(f, component, val);
                        if (debugEnabled) {
                            patchedFlags.add(component.getClass().getSimpleName() + "." + f.getName() + "=" + val);
                        }
                    }
                }
            });
        }
        if (debugEnabled && !patchedFlags.isEmpty()) {
            logger.debug("Patched {} cached javac flag(s): [{}]", patchedFlags.size(), String.join(", ", patchedFlags));
        }
    }

    @SuppressWarnings("EnumOrdinal") // Target enum ordinals define javac's version ordering
    private static void hookTransPatternsMinTarget(JavacContext context, String minTargetName, JabelLogger logger) {
        BindingResult<TransPatternsBindings> result = TRANS_PATTERNS.get(context.contextClass());
        TransPatternsBindings tp = result.value();
        if (tp == null) {
            logger.warn(
                    "Jabel could not raise TransPatterns target on this javac build;"
                            + " primitive pattern switches may fail under --release 8",
                    result.failure());
            return;
        }
        Enum<?> minConst = tp.targets().get(minTargetName);
        if (minConst == null) {
            logger.warn(
                    "Jabel could not raise TransPatterns target ({} missing) on this javac build;"
                            + " primitive pattern switches may fail under --release 8",
                    minTargetName);
            return;
        }
        Enum<?> def = tp.defaultTarget();
        Enum<?> chosen = def != null
                        && def.getDeclaringClass() == minConst.getDeclaringClass()
                        && def.ordinal() >= minConst.ordinal()
                ? def
                : minConst;
        context.hookSingleton(tp.transPatternsClass(), tp.transPatternsKey(), tp.ctor(), instance -> {
            JavacAccess.invoke(tp.targetSetter(), instance, chosen);
            logger.trace("Patched TransPatterns.target = {}", chosen);
        });
        logger.debug("Installed TransPatterns.target hook (minTarget={})", chosen);
    }

    private static void hookNoModuleExports(JavacContext context, Collection<String> packages, JabelLogger logger) {
        BindingResult<SymtabBindings> result = SYMTAB.get(context.contextClass());
        SymtabBindings sym = result.value();
        if (sym == null) {
            logger.warn(
                    "Jabel could not patch implicit java.base exports on this javac build;"
                            + " compact source files may require explicit imports",
                    result.failure());
            return;
        }
        context.hookSingleton(
                sym.symtabClass(),
                sym.symtabKey(),
                sym.ctor(),
                symtab -> exportIfNoModule(sym, symtab, packages, logger));
        logger.debug(
                "Installed Symtab.noModule implicit java.base export hook ({} candidate package(s))", packages.size());
    }

    @SuppressWarnings({"ReferenceEquality", "unchecked", "EmptyCatch"})
    private static void exportIfNoModule(
            SymtabBindings sym, Object symtab, Collection<String> packages, JabelLogger logger) {
        try {
            Object jb = JavacAccess.invoke(sym.javaBase(), symtab);
            Object nm = JavacAccess.invoke(sym.noModule(), symtab);
            Object namesObj = JavacAccess.invoke(sym.names(), symtab);
            if (jb == null || jb != nm || namesObj == null) {
                return;
            }
            Map<Object, Object> modMap = (Map<Object, Object>) JavacAccess.invoke(sym.modules(), symtab);
            Object nmName = JavacAccess.invoke(sym.modName(), nm);
            if (modMap != null && nmName != null) {
                modMap.putIfAbsent(nmName, nm);
            }
            Set<Object> existingReads = (Set<Object>) JavacAccess.invoke(sym.readModulesGetter(), nm);
            Set<Object> mutableReads = existingReads == null ? new HashSet<>() : new HashSet<>(existingReads);
            mutableReads.add(nm);
            JavacAccess.invoke(sym.readModulesSetter(), nm, mutableReads);

            if (JavacAccess.invoke(sym.requiresGetter(), nm) == null) {
                JavacAccess.invoke(sym.requiresSetter(), nm, Objects.requireNonNull(JavacAccess.invoke(sym.listNil())));
            }

            List<Object> directives = new ArrayList<>(packages.size());
            for (String pkg : packages) {
                try {
                    Object pkgSym = JavacAccess.invoke(
                            sym.enterPackage(), symtab, nm, JavacAccess.invoke(sym.namesFromString(), namesObj, pkg));
                    if (pkgSym == null) {
                        continue;
                    }
                    try {
                        JavacAccess.invoke(sym.pkgComplete(), pkgSym);
                    } catch (RuntimeException ignored) {
                    }
                    if (Boolean.TRUE.equals(JavacAccess.invoke(sym.pkgExists(), pkgSym))) {
                        directives.add(Objects.requireNonNull(JavacAccess.invoke(sym.exportsCtor(), pkgSym, null)));
                    }
                } catch (RuntimeException ignored) {
                }
            }
            JavacAccess.invoke(sym.exportsSetter(), nm, JavacAccess.invoke(sym.listFrom(), directives));
            logger.debug("Exported {} java.base package(s) to Symtab.noModule", directives.size());
        } catch (RuntimeException | LinkageError e) {
            logger.warn(
                    "Jabel could not patch implicit java.base exports on this javac build;"
                            + " compact source files may require explicit imports",
                    e);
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

    private record BindingResult<T>(
            @Nullable T value, @Nullable Throwable failure) {

        static <T> BindingResult<T> ok(T value) {
            return new BindingResult<>(value, null);
        }

        static <T> BindingResult<T> failed(Throwable failure) {
            return new BindingResult<>(null, failure);
        }
    }

    private record TransPatternsBindings(
            Map<String, Enum<?>> targets,
            @Nullable Enum<?> defaultTarget,
            Class<?> transPatternsClass,
            Object transPatternsKey,
            MethodHandle ctor,
            MethodHandle targetSetter) {

        static TransPatternsBindings load(Class<?> contextClass) throws ReflectiveOperationException {
            ClassLoader loader = contextClass.getClassLoader();
            Class<?> targetCls = Class.forName("com.sun.tools.javac.jvm.Target", true, loader);
            Map<String, Enum<?>> targets = JavacAccess.enumMap(targetCls);
            Enum<?> defaultTarget = null;
            try {
                if (JavacAccess.invoke(JavacAccess.getter(targetCls, "DEFAULT")) instanceof Enum<?> e) {
                    defaultTarget = e;
                }
            } catch (NoSuchFieldException ignored) {
                // DEFAULT field may not exist on all javac builds
            }

            Class<?> tpCls = Class.forName("com.sun.tools.javac.comp.TransPatterns", true, loader);
            Object key = Objects.requireNonNull(JavacAccess.invoke(JavacAccess.getter(tpCls, "transPatternsKey")));
            MethodHandle ctor = JavacAccess.constructor(tpCls, contextClass);
            MethodHandle targetSetter = JavacAccess.setter(tpCls, "target");
            return new TransPatternsBindings(targets, defaultTarget, tpCls, key, ctor, targetSetter);
        }
    }

    private record SymtabBindings(
            Class<?> symtabClass,
            Object symtabKey,
            MethodHandle ctor,
            MethodHandle javaBase,
            MethodHandle noModule,
            MethodHandle names,
            MethodHandle modules,
            MethodHandle modName,
            MethodHandle readModulesGetter,
            MethodHandle readModulesSetter,
            MethodHandle requiresGetter,
            MethodHandle requiresSetter,
            MethodHandle exportsSetter,
            MethodHandle listNil,
            MethodHandle listFrom,
            MethodHandle namesFromString,
            MethodHandle enterPackage,
            MethodHandle pkgComplete,
            MethodHandle pkgExists,
            MethodHandle exportsCtor) {

        static SymtabBindings load(Class<?> contextClass) throws ReflectiveOperationException {
            ClassLoader loader = contextClass.getClassLoader();
            Class<?> symtabCls = Class.forName("com.sun.tools.javac.code.Symtab", true, loader);
            Class<?> modSym = Class.forName("com.sun.tools.javac.code.Symbol$ModuleSymbol", true, loader);
            Class<?> pkgSymCls = Class.forName("com.sun.tools.javac.code.Symbol$PackageSymbol", true, loader);
            Class<?> nameCls = Class.forName("com.sun.tools.javac.util.Name", true, loader);
            Class<?> namesCls = Class.forName("com.sun.tools.javac.util.Names", true, loader);
            Class<?> listCls = Class.forName("com.sun.tools.javac.util.List", true, loader);
            Class<?> dirCls = Class.forName("com.sun.tools.javac.code.Directive$ExportsDirective", true, loader);

            Object key = Objects.requireNonNull(JavacAccess.invoke(JavacAccess.getter(symtabCls, "symtabKey")));
            MethodHandle ctor = JavacAccess.constructor(symtabCls, contextClass);
            return new SymtabBindings(
                    symtabCls,
                    key,
                    ctor,
                    JavacAccess.getter(symtabCls, "java_base"),
                    JavacAccess.getter(symtabCls, "noModule"),
                    JavacAccess.getter(symtabCls, "names"),
                    JavacAccess.getter(symtabCls, "modules"),
                    JavacAccess.getter(modSym, "name"),
                    JavacAccess.getter(modSym, "readModules"),
                    JavacAccess.setter(modSym, "readModules"),
                    JavacAccess.getter(modSym, "requires"),
                    JavacAccess.setter(modSym, "requires"),
                    JavacAccess.setter(modSym, "exports"),
                    JavacAccess.method(listCls, "nil"),
                    JavacAccess.method(listCls, "from", Iterable.class),
                    JavacAccess.method(namesCls, "fromString", String.class),
                    JavacAccess.method(symtabCls, "enterPackage", modSym, nameCls),
                    JavacAccess.method(pkgSymCls, "complete"),
                    JavacAccess.method(pkgSymCls, "exists"),
                    JavacAccess.constructor(dirCls, pkgSymCls, listCls));
        }
    }
}
