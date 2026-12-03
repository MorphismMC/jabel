package net.morphismmc.jabel.javac;

import com.sun.source.util.JavacTask;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.tools.JavaFileManager;
import net.lenni0451.reflect.Modules;
import org.jetbrains.annotations.CheckReturnValue;
import org.jspecify.annotations.Nullable;

/**
 * Encapsulates all reflective access to {@code com.sun.tools.javac.*} internals so the rest of Jabel
 * has zero compile-time coupling to internal javac packages.
 */
final class JavacInternals {

    private static final List<String> REQUIRED_ADD_OPENS = List.of(
            "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED");

    private static final Map<String, String> CACHED_ALLOW_FIELD_TO_FEATURE = Map.of(
            "allowRecords", "RECORDS",
            "allowSealed", "SEALED_CLASSES",
            "allowSealedTypes", "SEALED_CLASSES",
            "allowPatternSwitch", "PATTERN_SWITCH",
            "allowUnconditionalPatternsInstanceOf", "UNCONDITIONAL_PATTERN_IN_INSTANCEOF",
            "allowReifiableTypesInInstanceof", "REIFIABLE_TYPES_INSTANCEOF",
            "allowLocalVariableTypeInference", "LOCAL_VARIABLE_TYPE_INFERENCE",
            "allowYieldStatement", "SWITCH_EXPRESSION",
            "allowPrivateMembersInPermitsClause", "PRIVATE_MEMBERS_IN_PERMITS_CLAUSE");

    private static final Set<String> FEATURES_DISABLED_ON_JDK8 =
            Set.of("DEPRECATION_ON_IMPORT", "UNDERSCORE_IDENTIFIER");

    private static final String DISABLE_FIELD_ALLOW_DEPRECATION_ON_IMPORT = "allowDeprecationOnImport";

    private static final Map<String, FeatureLeaseState> ACTIVE_FEATURES = new HashMap<>();

    static {
        if (!canAccessInternals()) {
            try {
                Modules.openEntireModule(Class.forName("com.sun.tools.javac.util.Context"));
            } catch (Throwable t) {
                throw missingOpensException(t);
            }
        }
    }

    private JavacInternals() {}

    private static boolean canAccessInternals() {
        try {
            Class.forName("com.sun.tools.javac.util.Context")
                    .getDeclaredField("ht")
                    .setAccessible(true);
            return true;
        } catch (InaccessibleObjectException e) {
            return false;
        } catch (ReflectiveOperationException e) {
            // Unexpected javac layout: don't pre-judge — the real call reports it.
            return true;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, @Nullable Object> ht(Object context) throws ReflectiveOperationException {
        Field htField = context.getClass().getDeclaredField("ht");
        htField.setAccessible(true);
        return (Map<Object, @Nullable Object>) htField.get(context);
    }

    private interface InstanceFieldVisitor {
        void accept(Object target, Field field) throws IllegalAccessException;
    }

    /** Walks non-static declared fields across {@code com.sun.tools.javac.*} classes of {@code target}'s hierarchy. */
    private static void forEachJavacInstanceField(Object target, InstanceFieldVisitor visitor)
            throws IllegalAccessException {
        for (Class<?> cls = target.getClass(); cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            if (!cls.getName().startsWith("com.sun.tools.javac.")) {
                continue;
            }
            for (Field field : cls.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    visitor.accept(target, field);
                }
            }
        }
    }

    /**
     * Returns whether the current compilation targets Java 8 ({@code --release 8} /
     * {@code -source 8 -target 8}). Jabel must not attach to compilations for newer targets:
     * its {@code CLASS_OUTPUT} interception would clamp the classfile version to {@code v52}
     * while leaving Java 9+ bootstrap methods intact.
     */
    @SuppressWarnings("JavaReflectionInvocation")
    public static boolean isJava8Target(Object context) {
        try {
            Class<?> contextClass = Class.forName("com.sun.tools.javac.util.Context");
            Class<?> targetClass = Class.forName("com.sun.tools.javac.jvm.Target");
            Object target = targetClass.getMethod("instance", contextClass).invoke(null, context);
            return target instanceof Enum<?> targetEnum && "JDK1_8".equals(targetEnum.name());
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ReflectiveOperationException e) {
            // Unknown javac layout — preserve the historical behavior of always installing.
            return true;
        }
    }

    public static Object getContext(JavacTask task) {
        try {
            Class<?> basicTaskClass = Class.forName("com.sun.tools.javac.api.BasicJavacTask");
            Method getContext = basicTaskClass.getMethod("getContext");
            getContext.setAccessible(true);
            return getContext.invoke(task);
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to obtain javac Context from JavacTask: " + task.getClass(), e);
        }
    }

    public static JavaFileManager getFileManager(Object context) {
        try {
            Method get = context.getClass().getMethod("get", Class.class);
            get.setAccessible(true);
            return (JavaFileManager) get.invoke(context, JavaFileManager.class);
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to retrieve JavaFileManager from javac Context", e);
        }
    }

    public static void replaceFileManager(
            Object context, JavacTask task, JavaFileManager originalFm, JavaFileManager replacement) {
        try {
            Class<?> contextClass = context.getClass();
            Method keyMethod = contextClass.getDeclaredMethod("key", Class.class);
            keyMethod.setAccessible(true);
            Object key = keyMethod.invoke(context, JavaFileManager.class);

            Map<Object, @Nullable Object> ht = ht(context);
            ht.put(key, replacement);

            // Patch already-instantiated javac singletons (ClassFinder, ClassWriter, JavaCompiler, etc.)
            for (Object value : ht.values()) {
                if (value != null && value.getClass().getName().startsWith("com.sun.tools.javac.")) {
                    patchFileManagerFields(value, originalFm, replacement);
                }
            }
            patchFileManagerFields(task, originalFm, replacement);
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to replace JavaFileManager in javac Context", e);
        }
    }

    public static void syncCachedFeatureFlags(Object context, Set<String> unlockedFeatures) {
        if (unlockedFeatures.isEmpty()) {
            return;
        }
        try {
            for (Object value : ht(context).values()) {
                if (value == null || !value.getClass().getName().startsWith("com.sun.tools.javac.")) {
                    continue;
                }
                forEachJavacInstanceField(value, (target, field) -> {
                    if (field.getType() != boolean.class) {
                        return;
                    }
                    String feature = CACHED_ALLOW_FIELD_TO_FEATURE.get(field.getName());
                    boolean enable = true;
                    if (feature == null && DISABLE_FIELD_ALLOW_DEPRECATION_ON_IMPORT.equals(field.getName())) {
                        feature = "DEPRECATION_ON_IMPORT";
                        enable = false;
                    }
                    if (feature != null && unlockedFeatures.contains(feature)) {
                        field.setAccessible(true);
                        field.setBoolean(target, enable);
                    }
                });
            }
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to synchronize cached javac feature flags", e);
        }
    }

    @SuppressWarnings("ReferenceEquality") // identity is the semantic: patch fields holding that exact FM instance
    private static void patchFileManagerFields(Object target, JavaFileManager originalFm, JavaFileManager replacement)
            throws IllegalAccessException {
        forEachJavacInstanceField(target, (t, field) -> {
            if (JavaFileManager.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                if (field.get(t) == originalFm && field.getType().isInstance(replacement)) {
                    field.set(t, replacement);
                }
            }
        });
    }

    @CheckReturnValue // dropping the lease leaks the patched minLevel JVM-wide
    @SuppressWarnings({"EnumOrdinal", "EmptyCatch"
    }) // ordinal() indexes javac's preview switchmap; lease restore is best-effort
    public static FeatureUnlockLease unlockFeatures(Set<String> featureNames) {
        if (featureNames.isEmpty()) {
            return () -> {};
        }
        try {
            Class<?> sourceClass = Class.forName("com.sun.tools.javac.code.Source");
            Class<?> featureClass = Class.forName("com.sun.tools.javac.code.Source$Feature");

            Object jdk8 = Enum.valueOf(sourceClass.asSubclass(Enum.class), "JDK8");
            Object jdk9 = Enum.valueOf(sourceClass.asSubclass(Enum.class), "JDK9");
            Field minLevelField = featureClass.getDeclaredField("minLevel");
            minLevelField.setAccessible(true);

            Object[] enumConstants = featureClass.getEnumConstants();
            Map<String, Object> byName = new HashMap<>();
            if (enumConstants != null) {
                for (Object constant : enumConstants) {
                    byName.put(((Enum<?>) constant).name(), constant);
                }
            }

            int[] previewSwitchMap = loadPreviewSwitchMap();

            Set<String> effectiveFeatures = new LinkedHashSet<>(featureNames);
            if (effectiveFeatures.contains("UNNAMED_VARIABLES") && byName.containsKey("UNNAMED_VARIABLES")) {
                effectiveFeatures.add("UNDERSCORE_IDENTIFIER");
            }

            Set<String> acquired = new LinkedHashSet<>();
            synchronized (ACTIVE_FEATURES) {
                for (String name : effectiveFeatures) {
                    Object featureConst = byName.get(name);
                    if (featureConst == null) {
                        continue; // Feature introduced in a newer JDK than the running compiler
                    }
                    FeatureLeaseState state = ACTIVE_FEATURES.get(name);
                    if (state == null) {
                        Object originalMinLevel = minLevelField.get(featureConst);
                        int ordinal = ((Enum<?>) featureConst).ordinal();
                        int originalPreviewCase = (previewSwitchMap != null && ordinal < previewSwitchMap.length)
                                ? previewSwitchMap[ordinal]
                                : 0;
                        state = new FeatureLeaseState(featureConst, originalMinLevel, ordinal, originalPreviewCase);
                        ACTIVE_FEATURES.put(name, state);
                        Object targetMinLevel = FEATURES_DISABLED_ON_JDK8.contains(name) ? jdk9 : jdk8;
                        minLevelField.set(featureConst, targetMinLevel);
                        if (previewSwitchMap != null && originalPreviewCase != 0) {
                            previewSwitchMap[ordinal] = 0;
                        }
                    }
                    state.refCount++;
                    acquired.add(name);
                }
            }

            return new FeatureUnlockLease() {
                private boolean closed;

                @Override
                public void close() {
                    synchronized (ACTIVE_FEATURES) {
                        if (closed) {
                            return;
                        }
                        closed = true;
                        for (String name : acquired) {
                            FeatureLeaseState state = ACTIVE_FEATURES.get(name);
                            if (state != null) {
                                state.refCount--;
                                if (state.refCount <= 0) {
                                    ACTIVE_FEATURES.remove(name);
                                    try {
                                        minLevelField.set(state.featureConstant, state.originalMinLevel);
                                    } catch (IllegalAccessException ignored) {
                                    }
                                    if (previewSwitchMap != null
                                            && state.originalPreviewCase != 0
                                            && state.featureOrdinal < previewSwitchMap.length) {
                                        previewSwitchMap[state.featureOrdinal] = state.originalPreviewCase;
                                    }
                                }
                            }
                        }
                    }
                }
            };
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to unlock Source.Feature levels", e);
        }
    }

    private static int @Nullable [] loadPreviewSwitchMap() {
        try {
            Class<?> previewSwitchClass = Class.forName("com.sun.tools.javac.code.Preview$1");
            Field mapField = previewSwitchClass.getDeclaredField("$SwitchMap$com$sun$tools$javac$code$Source$Feature");
            mapField.setAccessible(true);
            return (int[]) mapField.get(null);
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ClassNotFoundException | NoSuchFieldException | IllegalAccessException e) {
            return null;
        }
    }

    /**
     * Raises {@code TransPatterns.target} to {@code Target.DEFAULT} (&gt;= {@code JDK1_23}) for the
     * current {@code Context} when {@code PRIMITIVE_PATTERNS} is unlocked so javac does not force
     * primitive {@code switch} selectors to {@code java.lang.Object} / emit {@code NULLCHK}.
     */
    @SuppressWarnings("JavaReflectionInvocation")
    public static void configureTransPatternsTarget(Object context, Set<String> unlockedFeatures) {
        if (!unlockedFeatures.contains("PRIMITIVE_PATTERNS")) {
            return;
        }
        try {
            Class<?> targetClass = Class.forName("com.sun.tools.javac.jvm.Target");
            Enum<?> jdk23 = null;
            Object[] constants = targetClass.getEnumConstants();
            if (constants != null) {
                for (Object constant : constants) {
                    if (constant instanceof Enum<?> enumConst && "JDK1_23".equals(enumConst.name())) {
                        jdk23 = enumConst;
                        break;
                    }
                }
            }
            if (jdk23 == null) {
                return;
            }

            Enum<?> targetToUse = getTargetToUse(jdk23, targetClass);

            Class<?> contextClass = Class.forName("com.sun.tools.javac.util.Context");
            Class<?> transPatternsClass = Class.forName("com.sun.tools.javac.comp.TransPatterns");
            Method instanceMethod = transPatternsClass.getMethod("instance", contextClass);
            Object transPatterns = instanceMethod.invoke(null, context);
            if (transPatterns != null) {
                Field targetField = transPatternsClass.getDeclaredField("target");
                targetField.setAccessible(true);
                targetField.set(transPatterns, targetToUse);
            }
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException ignored) {
            // Host JDK does not have this javac target/class layout.
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to configure TransPatterns target", e);
        }
    }

    @SuppressWarnings("EnumOrdinal") // Target enum ordinals are javac's version ordering
    private static Enum<?> getTargetToUse(Enum<?> jdk23, Class<?> targetClass) throws IllegalAccessException {
        Enum<?> targetToUse = jdk23;
        try {
            Field defaultField = targetClass.getDeclaredField("DEFAULT");
            defaultField.setAccessible(true);
            Object defaultVal = defaultField.get(null);
            if (defaultVal instanceof Enum<?> defaultEnum
                    && defaultEnum.getDeclaringClass() == jdk23.getDeclaringClass()
                    && defaultEnum.ordinal() >= jdk23.ordinal()) {
                targetToUse = defaultEnum;
            }
        } catch (NoSuchFieldException ignored) {
            // Fall back to JDK1_23 when Target.DEFAULT is absent.
        }
        return targetToUse;
    }

    @SuppressWarnings("JavaReflectionInvocation")
    public static void reportWarning(Object context, String message) {
        if (message.isEmpty()) {
            return;
        }
        try {
            Class<?> contextClass = Class.forName("com.sun.tools.javac.util.Context");
            Class<?> logClass = Class.forName("com.sun.tools.javac.util.Log");
            Method instanceMethod = logClass.getMethod("instance", contextClass);
            Object log = instanceMethod.invoke(null, context);
            if (log == null) {
                return;
            }
            Class<?> warningClass = Class.forName("com.sun.tools.javac.util.JCDiagnostic$Warning");
            Constructor<?> ctor = warningClass.getConstructor(String.class, String.class, Object[].class);
            Object warning = ctor.newInstance("compiler", "proc.messager", new Object[] {message});
            Method warnMethod = logClass.getMethod("warning", warningClass);
            warnMethod.invoke(log, warning);
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ReflectiveOperationException ignored) {
            // Best-effort warning emission across javac builds.
        }
    }

    /**
     * Populates {@code Symtab.noModule} (aliased as {@code java_base} under {@code --release 8})
     * with {@code java.base} exports that exist in {@code --release 8}'s {@code ct.sym} so JEP 512
     * compact source files' implicit {@code import module java.base} succeeds without enabling the
     * full module system or loosening {@code --release 8} API boundaries.
     */
    @SuppressWarnings({"unchecked", "EmptyCatch", "ReferenceEquality", "JavaReflectionInvocation"})
    // per-package completion/entry is best-effort; symbol identity is the semantic
    public static void configureImplicitClassJavaBaseImports(Object context, Set<String> unlockedFeatures) {
        if (!unlockedFeatures.contains("IMPLICIT_CLASSES")) {
            return;
        }
        try {
            Class<?> featureClass = Class.forName("com.sun.tools.javac.code.Source$Feature");
            try {
                var unused = Enum.valueOf(featureClass.asSubclass(Enum.class), "IMPLICIT_CLASSES");
            } catch (IllegalArgumentException notSupportedOnHostJdk) {
                return;
            }

            Class<?> contextClass = Class.forName("com.sun.tools.javac.util.Context");
            Class<?> symtabClass = Class.forName("com.sun.tools.javac.code.Symtab");
            Class<?> namesClass = Class.forName("com.sun.tools.javac.util.Names");
            Class<?> nameClass = Class.forName("com.sun.tools.javac.util.Name");
            Class<?> moduleSymbolClass = Class.forName("com.sun.tools.javac.code.Symbol$ModuleSymbol");
            Class<?> packageSymbolClass = Class.forName("com.sun.tools.javac.code.Symbol$PackageSymbol");
            Class<?> javacListClass = Class.forName("com.sun.tools.javac.util.List");
            Class<?> exportsDirectiveClass = Class.forName("com.sun.tools.javac.code.Directive$ExportsDirective");

            Object symtab = symtabClass.getMethod("instance", contextClass).invoke(null, context);
            Object names = namesClass.getMethod("instance", contextClass).invoke(null, context);
            if (symtab == null || names == null) {
                return;
            }

            Field javaBaseField = symtabClass.getField("java_base");
            Field noModuleField = symtabClass.getField("noModule");
            Object javaBase = javaBaseField.get(symtab);
            Object noModule = noModuleField.get(symtab);
            if (javaBase == null || javaBase != noModule) {
                return;
            }

            Field modulesField = symtabClass.getDeclaredField("modules");
            modulesField.setAccessible(true);
            Map<Object, Object> modules = (Map<Object, Object>) modulesField.get(symtab);
            Field symNameField = moduleSymbolClass.getField("name");
            Object noModuleName = symNameField.get(noModule);
            if (modules != null && noModuleName != null) {
                modules.putIfAbsent(noModuleName, noModule);
            }

            Field readModulesField = moduleSymbolClass.getField("readModules");
            Set<Object> existingReads = (Set<Object>) readModulesField.get(noModule);
            Set<Object> mutableReads = existingReads == null ? new HashSet<>() : new HashSet<>(existingReads);
            mutableReads.add(noModule);
            readModulesField.set(noModule, mutableReads);

            Field requiresField = moduleSymbolClass.getField("requires");
            if (requiresField.get(noModule) == null) {
                Object nilList = javacListClass.getMethod("nil").invoke(null);
                requiresField.set(noModule, nilList);
            }

            Method fromString = namesClass.getMethod("fromString", String.class);
            Method enterPackage = symtabClass.getMethod("enterPackage", moduleSymbolClass, nameClass);
            Method pkgComplete = packageSymbolClass.getMethod("complete");
            Method pkgExists = packageSymbolClass.getMethod("exists");
            Constructor<?> exportsCtor = exportsDirectiveClass.getConstructor(packageSymbolClass, javacListClass);

            List<Object> directives = new ArrayList<>();
            ModuleLayer.boot().findModule("java.base").ifPresent(mod -> {
                for (String pkg : mod.getPackages()) {
                    if (!mod.isExported(pkg) || "java.lang.constant".equals(pkg) || "java.lang.runtime".equals(pkg)) {
                        continue;
                    }
                    try {
                        Object pkgName = fromString.invoke(names, pkg);
                        Object pkgSym = enterPackage.invoke(symtab, noModule, pkgName);
                        try {
                            pkgComplete.invoke(pkgSym);
                        } catch (Throwable ignored) {
                        }
                        if (Boolean.TRUE.equals(pkgExists.invoke(pkgSym))) {
                            directives.add(exportsCtor.newInstance(pkgSym, null));
                        }
                    } catch (ReflectiveOperationException ignored) {
                    }
                }
            });

            Object javacDirectives =
                    javacListClass.getMethod("from", Iterable.class).invoke(null, directives);
            Field exportsField = moduleSymbolClass.getField("exports");
            exportsField.set(noModule, javacDirectives);
        } catch (InaccessibleObjectException e) {
            throw missingOpensException(e);
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException ignored) {
            // Host JDK does not expose expected module fields.
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to configure implicit class java.base exports", e);
        }
    }

    private static IllegalStateException missingOpensException(@Nullable Throwable cause) {
        return new IllegalStateException(
                "Jabel requires the following JVM flags on the javac process:\n  "
                        + String.join("\n  ", REQUIRED_ADD_OPENS),
                cause);
    }

    public interface FeatureUnlockLease extends AutoCloseable {
        @Override
        void close();
    }

    private static final class FeatureLeaseState {
        final Object featureConstant;
        final Object originalMinLevel;
        final int featureOrdinal;
        final int originalPreviewCase;
        int refCount;

        FeatureLeaseState(
                Object featureConstant, Object originalMinLevel, int featureOrdinal, int originalPreviewCase) {
            this.featureConstant = featureConstant;
            this.originalMinLevel = originalMinLevel;
            this.featureOrdinal = featureOrdinal;
            this.originalPreviewCase = originalPreviewCase;
        }
    }
}
