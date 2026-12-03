package net.morphismmc.jabel.javac;

import com.sun.source.util.JavacTask;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import javax.tools.JavaFileManager;
import net.lenni0451.reflect.Modules;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.LogLevel;
import org.jspecify.annotations.Nullable;

/**
 * Unified reflective bridge to {@code com.sun.tools.javac.*} internals: progressive module access
 * (standard {@link AccessibleObject#setAccessible} first, falling back once per named compiler
 * {@link Module} to {@link Modules#openEntireModule}), {@link ClassValue}-cached {@code Context}
 * and {@code Source.Feature} bindings per compiler {@link ClassLoader}, lazy {@code Context$Factory}
 * hooks, and diagnostic/file-manager manipulation.
 */
final class JavacInternals {

    private static final String JAVAC_PREFIX = "com.sun.tools.javac.";
    private static final String CONTEXT_CLASS = "com.sun.tools.javac.util.Context";
    private static final List<String> REQUIRED_ADD_OPENS = List.of(
            "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED");
    private static final ClassValue<Bindings> BINDINGS = new ClassValue<>() {
        @Override
        protected Bindings computeValue(Class<?> contextClass) {
            return new Bindings(contextClass);
        }
    };
    private static final Set<String> OPENED_MODULES = ConcurrentHashMap.newKeySet();

    private final JavacTask task;
    private final Object rawContext;
    private final Bindings bindings;
    private volatile @Nullable Object cachedLog;

    private JavacInternals(JavacTask task, Object rawContext, Bindings bindings) {
        this.task = task;
        this.rawContext = rawContext;
        this.bindings = bindings;
    }

    static JavacInternals of(JavacTask task) {
        try {
            Method getContext = requireMethod(task.getClass(), "getContext");
            Object rawContext =
                    Objects.requireNonNull(invoke(getContext, task), "BasicJavacTask.getContext() returned null");
            return new JavacInternals(task, rawContext, BINDINGS.get(findContextBaseClass(rawContext.getClass())));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(
                    "JavacTask exposes no getContext(): " + task.getClass().getName(), e);
        }
    }

    @SuppressWarnings("ReferenceEquality") // identity check matches fields holding the exact original instance
    private static void replaceFileManagerFields(Object target, JavaFileManager original, JavaFileManager replacement) {
        forEachJavacField(target, f -> {
            if (JavaFileManager.class.isAssignableFrom(f.getType())) {
                Field af = open(f);
                if (getField(af, target) == original && af.getType().isInstance(replacement)) {
                    setField(af, target, replacement);
                }
            }
        });
    }

    private static MissingOpensException missingOpensException(Throwable cause) {
        return new MissingOpensException(
                "Jabel cannot access jdk.compiler internals on this JVM. Add JVM arguments:\n  "
                        + String.join("\n  ", REQUIRED_ADD_OPENS),
                cause);
    }

    private static <T extends AccessibleObject & Member> T open(T member) {
        try {
            member.setAccessible(true);
            return member;
        } catch (InaccessibleObjectException first) {
            Class<?> owner = member.getDeclaringClass();
            Module module = owner.getModule();
            if (module.isNamed()) {
                synchronized (module) {
                    try {
                        member.setAccessible(true);
                        return member;
                    } catch (InaccessibleObjectException stillClosed) {
                        try {
                            Modules.openEntireModule(owner);
                            OPENED_MODULES.add(module.getName());
                        } catch (Throwable t) {
                            first.addSuppressed(t);
                            throw missingOpensException(first);
                        }
                    }
                }
            }
            try {
                member.setAccessible(true);
                return member;
            } catch (InaccessibleObjectException second) {
                throw missingOpensException(second);
            }
        }
    }

    static Set<String> openedModules() {
        return Set.copyOf(OPENED_MODULES);
    }

    private static void forEachJavacField(Object target, Consumer<Field> consumer) {
        for (Class<?> cls = target.getClass(); cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            if (cls.getName().startsWith(JAVAC_PREFIX)) {
                for (Field f : cls.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers())) {
                        consumer.accept(f);
                    }
                }
            }
        }
    }

    private static Class<?> findContextBaseClass(Class<?> cls) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            if (CONTEXT_CLASS.equals(c.getName())) {
                return c;
            }
        }
        return cls;
    }

    private static Field requireField(Class<?> owner, String name) throws NoSuchFieldException {
        Field f = findField(owner, name);
        if (f == null) {
            throw new NoSuchFieldException(owner.getName() + "." + name);
        }
        return open(f);
    }

    private static @Nullable Field findField(Class<?> owner, String name) {
        for (Class<?> cls = owner; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            try {
                return cls.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // Continue walking superclass hierarchy
            }
        }
        return null;
    }

    private static Method requireMethod(Class<?> owner, String name, Class<?>... params) throws NoSuchMethodException {
        for (Class<?> cls = owner; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            try {
                return open(cls.getDeclaredMethod(name, params));
            } catch (NoSuchMethodException ignored) {
                // Continue walking superclass hierarchy
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + name);
    }

    private static @Nullable Object getField(Field f, @Nullable Object target) {
        try {
            return f.get(target);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void setField(Field f, @Nullable Object target, @Nullable Object value) {
        try {
            f.set(target, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static @Nullable Object invoke(Method m, @Nullable Object target, @Nullable Object... args) {
        try {
            return m.invoke(target, args);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException(cause != null ? cause : e);
        }
    }

    private static Object newInstance(Constructor<?> ctor, @Nullable Object... args) {
        try {
            return ctor.newInstance(args);
        } catch (ReflectiveOperationException e) {
            Throwable cause = e instanceof InvocationTargetException ite ? ite.getCause() : null;
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException(cause != null ? cause : e);
        }
    }

    private static Enum<?>[] enumValues(Class<?> enumClass) {
        Object[] constants = enumClass.getEnumConstants();
        if (constants == null) {
            throw new IllegalStateException("Not an enum class: " + enumClass.getName());
        }
        Enum<?>[] res = new Enum<?>[constants.length];
        for (int i = 0; i < constants.length; i++) {
            res[i] = (Enum<?>) constants[i];
        }
        return res;
    }

    private static Map<String, Enum<?>> enumMap(Class<?> enumClass) {
        Map<String, Enum<?>> map = new HashMap<>();
        for (Enum<?> e : enumValues(enumClass)) {
            map.put(e.name(), e);
        }
        return map;
    }

    @Nullable
    String targetName() {
        try {
            Class<?> targetCls = loadClass("com.sun.tools.javac.jvm.Target");
            Method instance = open(targetCls.getMethod("instance", bindings.contextClass));
            Object value = invoke(instance, null, rawContext);
            return value instanceof Enum<?> e ? e.name() : (value != null ? value.toString() : null);
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    Map<String, FeatureHandle> features() {
        return bindings.features;
    }

    JavaFileManager fileManager() {
        return (JavaFileManager) Objects.requireNonNull(
                invoke(bindings.contextGet, rawContext, JavaFileManager.class),
                "javac Context returned no JavaFileManager");
    }

    void replaceFileManager(JavaFileManager original, JavaFileManager replacement) {
        Object key = Objects.requireNonNull(invoke(bindings.contextKey, rawContext, JavaFileManager.class));
        bindings.ht(rawContext).put(key, replacement);
        for (Object component : liveComponents()) {
            replaceFileManagerFields(component, original, replacement);
        }
        if (task.getClass().getName().startsWith(JAVAC_PREFIX)) {
            replaceFileManagerFields(task, original, replacement);
        }
    }

    JabelLogger.Sink createLogSink() {
        return (level, message) -> {
            switch (level) {
                case ERROR -> error(message);
                case WARN -> warn(message);
                case INFO, DEBUG, TRACE -> note(message);
                case OFF -> {}
            }
        };
    }

    @SuppressWarnings("EmptyCatch")
    // best-effort diagnostic emission across javac builds
    private void error(String message) {
        if (message.isEmpty()) {
            return;
        }
        LogBindings log = bindings.log;
        if (log == null || log.errorCtor == null || log.logError == null) {
            return;
        }
        try {
            Object logObj = logInstance(log);
            if (logObj == null) {
                return;
            }
            Object diag = newInstance(log.errorCtor, "compiler", "proc.messager", new Object[] {message});
            invoke(log.logError, logObj, diag);
        } catch (MissingOpensException e) {
            throw e;
        } catch (RuntimeException ignored) {
        }
    }

    @SuppressWarnings("EmptyCatch")
    // best-effort diagnostic emission across javac builds
    private void warn(String message) {
        if (message.isEmpty()) {
            return;
        }
        LogBindings log = bindings.log;
        if (log == null || log.warningCtor == null || log.logWarning == null) {
            return;
        }
        try {
            Object logObj = logInstance(log);
            if (logObj == null) {
                return;
            }
            Object diag = newInstance(log.warningCtor, "compiler", "proc.messager", new Object[] {message});
            invoke(log.logWarning, logObj, diag);
        } catch (MissingOpensException e) {
            throw e;
        } catch (RuntimeException ignored) {
        }
    }

    @SuppressWarnings("EmptyCatch")
    // best-effort notice emission across javac builds
    private void note(String message) {
        if (message.isEmpty()) {
            return;
        }
        LogBindings log = bindings.log;
        if (log == null || log.noticeKind == null || log.printRawLines == null) {
            return;
        }
        try {
            Object logObj = logInstance(log);
            if (logObj == null) {
                return;
            }
            invoke(log.printRawLines, logObj, log.noticeKind, message);
            if (log.flushKind != null) {
                invoke(log.flushKind, logObj, log.noticeKind);
            }
        } catch (MissingOpensException e) {
            throw e;
        } catch (RuntimeException ignored) {
        }
    }

    private @Nullable Object logInstance(LogBindings log) {
        Object instance = cachedLog;
        if (instance == null) {
            instance = invoke(log.logInstance, null, rawContext);
            cachedLog = instance;
        }
        return instance;
    }

    void patchCachedBooleanFlags(Map<String, Boolean> flagValues, JabelLogger logger) {
        if (flagValues.isEmpty()) {
            return;
        }
        boolean debugEnabled = logger.isEnabled(LogLevel.DEBUG);
        List<String> patchedFlags = debugEnabled ? new ArrayList<>() : List.of();
        for (Object component : liveComponents()) {
            forEachJavacField(component, f -> {
                if (f.getType() == boolean.class) {
                    Boolean val = flagValues.get(f.getName());
                    if (val != null) {
                        setField(open(f), component, val);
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
    void hookTransPatternsMinTarget(String minTargetName, JabelLogger logger) {
        try {
            TransPatternsBindings tp = bindings.transPatterns();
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
            hookSingleton(tp.transPatternsClass(), tp.transPatternsKey(), tp.ctor(), instance -> {
                setField(tp.targetField(), instance, chosen);
                logger.trace("Patched TransPatterns.target = {}", chosen);
            });
            logger.debug("Installed TransPatterns.target hook (minTarget={})", chosen);
        } catch (MissingOpensException e) {
            throw e;
        } catch (ReflectiveOperationException | LinkageError e) {
            logger.warn(
                    "Jabel could not raise TransPatterns target on this javac build;"
                            + " primitive pattern switches may fail under --release 8",
                    e);
        }
    }

    void hookNoModuleExports(Collection<String> packages, JabelLogger logger) {
        try {
            SymtabBindings sym = bindings.symtab();
            hookSingleton(
                    sym.symtabClass(),
                    sym.symtabKey(),
                    sym.ctor(),
                    symtab -> exportIfNoModule(sym, symtab, packages, logger));
            logger.debug(
                    "Installed Symtab.noModule implicit java.base export hook ({} candidate package(s))",
                    packages.size());
        } catch (MissingOpensException e) {
            throw e;
        } catch (ReflectiveOperationException | LinkageError e) {
            logger.warn(
                    "Jabel could not patch implicit java.base exports on this javac build;"
                            + " compact source files may require explicit imports",
                    e);
        }
    }

    @SuppressWarnings({"ReferenceEquality", "unchecked", "EmptyCatch"})
    private static void exportIfNoModule(
            SymtabBindings sym, Object symtab, Collection<String> packages, JabelLogger logger) {
        try {
            Object jb = getField(sym.javaBase(), symtab);
            Object nm = getField(sym.noModule(), symtab);
            Object namesObj = getField(sym.names(), symtab);
            if (jb == null || jb != nm || namesObj == null) {
                return;
            }
            Map<Object, Object> modMap = (Map<Object, Object>) getField(sym.modules(), symtab);
            Object nmName = getField(sym.modName(), nm);
            if (modMap != null && nmName != null) {
                modMap.putIfAbsent(nmName, nm);
            }
            Set<Object> existingReads = (Set<Object>) getField(sym.readModules(), nm);
            Set<Object> mutableReads = existingReads == null ? new HashSet<>() : new HashSet<>(existingReads);
            mutableReads.add(nm);
            setField(sym.readModules(), nm, mutableReads);

            if (getField(sym.requires(), nm) == null) {
                setField(sym.requires(), nm, Objects.requireNonNull(invoke(sym.listNil(), null)));
            }

            List<Object> directives = new ArrayList<>(packages.size());
            for (String pkg : packages) {
                try {
                    Object pkgSym =
                            invoke(sym.enterPackage(), symtab, nm, invoke(sym.namesFromString(), namesObj, pkg));
                    if (pkgSym == null) {
                        continue;
                    }
                    try {
                        invoke(sym.pkgComplete(), pkgSym);
                    } catch (MissingOpensException e) {
                        throw e;
                    } catch (RuntimeException ignored) {
                    }
                    if (Boolean.TRUE.equals(invoke(sym.pkgExists(), pkgSym))) {
                        directives.add(newInstance(sym.exportsCtor(), pkgSym, null));
                    }
                } catch (MissingOpensException e) {
                    throw e;
                } catch (RuntimeException ignored) {
                }
            }
            setField(sym.exports(), nm, invoke(sym.listFrom(), null, directives));
            logger.debug("Exported {} java.base package(s) to Symtab.noModule", directives.size());
        } catch (MissingOpensException e) {
            throw e;
        } catch (RuntimeException | LinkageError e) {
            logger.warn(
                    "Jabel could not patch implicit java.base exports on this javac build;"
                            + " compact source files may require explicit imports",
                    e);
        }
    }

    private List<Object> liveComponents() {
        Map<Object, @Nullable Object> ht = bindings.ht(rawContext);
        List<Object> list = new ArrayList<>(ht.size());
        for (Object v : ht.values()) {
            if (v != null
                    && !bindings.factoryInterface.isInstance(v)
                    && v.getClass().getName().startsWith(JAVAC_PREFIX)) {
                list.add(v);
            }
        }
        return list;
    }

    @SuppressWarnings("ReferenceEquality") // proxy == args[0] is standard Object.equals identity semantics
    private void hookSingleton(Class<?> cls, Object key, Constructor<?> ctor, Consumer<Object> patch) {
        Map<Object, @Nullable Object> ht = bindings.ht(rawContext);
        Object existing = ht.get(key);
        if (cls.isInstance(existing)) {
            patch.accept(existing);
            return;
        }
        Object prev = bindings.factoryInterface.isInstance(existing) ? existing : null;
        ClassLoader loader = bindings.loader();
        if (loader == null) {
            loader = JavacInternals.class.getClassLoader();
        }
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {bindings.factoryInterface}, (p, method, args) -> {
            String name = method.getName();
            if ("make".equals(name) && args != null && args.length == 1) {
                Object instance =
                        prev != null ? invoke(bindings.factoryMake, prev, args[0]) : newInstance(ctor, args[0]);
                if (instance != null) {
                    patch.accept(instance);
                }
                return instance;
            }
            if ("equals".equals(name) && args != null && args.length == 1) {
                return p == args[0];
            }
            if ("hashCode".equals(name)) {
                return System.identityHashCode(p);
            }
            if ("toString".equals(name)) {
                return "JabelContextFactoryProxy";
            }
            throw new UnsupportedOperationException("Unexpected method: " + method);
        });
        ht.put(key, proxy);
    }

    private Class<?> loadClass(String name) throws ClassNotFoundException {
        return Class.forName(name, true, bindings.loader());
    }

    /**
     * Pre-bound handle to a single {@code Source.Feature} enum constant.
     */
    static final class FeatureHandle {

        private final Enum<?> raw;
        private final Field minLevelField;
        private final Map<String, Enum<?>> sources;
        private final int @Nullable [] previewSwitchMap;

        private FeatureHandle(
                Enum<?> raw, Field minLevelField, Map<String, Enum<?>> sources, int @Nullable [] previewSwitchMap) {
            this.raw = raw;
            this.minLevelField = minLevelField;
            this.sources = sources;
            this.previewSwitchMap = previewSwitchMap;
        }

        String minLevel() {
            Object level = getField(minLevelField, raw);
            return level instanceof Enum<?> s ? s.name() : String.valueOf(level);
        }

        void setMinLevel(String sourceName) {
            Enum<?> source = sources.get(sourceName);
            if (source == null) {
                throw new IllegalStateException("No javac Source constant named " + sourceName);
            }
            setField(minLevelField, raw, source);
        }

        @SuppressWarnings("EnumOrdinal")
        // ordinal() indexes javac's synthetic Preview$1 switchmap
        int previewSwitchCase() {
            int ordinal = raw.ordinal();
            return previewSwitchMap != null && ordinal < previewSwitchMap.length ? previewSwitchMap[ordinal] : 0;
        }

        @SuppressWarnings("EnumOrdinal")
        // ordinal() indexes javac's synthetic Preview$1 switchmap
        void setPreviewSwitchCase(int value) {
            int ordinal = raw.ordinal();
            if (previewSwitchMap != null && ordinal < previewSwitchMap.length) {
                previewSwitchMap[ordinal] = value;
            }
        }
    }

    private static final class Bindings {
        final Class<?> contextClass;
        final Class<?> factoryInterface;
        final Method contextGet;
        final Method contextKey;
        final Field contextHt;
        final Method factoryMake;
        final Map<String, FeatureHandle> features;
        final @Nullable LogBindings log;
        private volatile @Nullable TransPatternsBindings transPatterns;
        private volatile @Nullable SymtabBindings symtab;

        Bindings(Class<?> contextClass) {
            this.contextClass = contextClass;
            ClassLoader loader = contextClass.getClassLoader();
            try {
                this.factoryInterface = Class.forName("com.sun.tools.javac.util.Context$Factory", true, loader);
                this.contextGet = open(contextClass.getMethod("get", Class.class));
                this.contextKey = requireMethod(contextClass, "key", Class.class);
                this.contextHt = requireField(contextClass, "ht");
                this.factoryMake = open(factoryInterface.getMethod("make", contextClass));
                this.features = loadFeatures(loader);
                this.log = LogBindings.tryLoad(contextClass, loader);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to bind javac Context for " + contextClass.getName(), e);
            }
        }

        private static Map<String, FeatureHandle> loadFeatures(@Nullable ClassLoader loader)
                throws ReflectiveOperationException {
            Class<?> sourceClass = Class.forName("com.sun.tools.javac.code.Source", true, loader);
            Class<?> featureClass = Class.forName("com.sun.tools.javac.code.Source$Feature", true, loader);
            Field minLevel = requireField(featureClass, "minLevel");
            Map<String, Enum<?>> sources = Collections.unmodifiableMap(enumMap(sourceClass));
            int[] switchMap = tryLoadPreviewSwitchMap(loader);
            Map<String, FeatureHandle> handles = new HashMap<>();
            for (Enum<?> f : enumValues(featureClass)) {
                handles.put(f.name(), new FeatureHandle(f, minLevel, sources, switchMap));
            }
            return Collections.unmodifiableMap(handles);
        }

        private static int @Nullable [] tryLoadPreviewSwitchMap(@Nullable ClassLoader loader) {
            try {
                Class<?> cls = Class.forName("com.sun.tools.javac.code.Preview$1", true, loader);
                Object raw = requireField(cls, "$SwitchMap$com$sun$tools$javac$code$Source$Feature")
                        .get(null);
                return raw instanceof int[] arr ? arr : null;
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
        }

        @Nullable
        ClassLoader loader() {
            return contextClass.getClassLoader();
        }

        @SuppressWarnings("unchecked")
        Map<Object, @Nullable Object> ht(Object rawContext) {
            return (Map<Object, @Nullable Object>) Objects.requireNonNull(getField(contextHt, rawContext));
        }

        TransPatternsBindings transPatterns() throws ReflectiveOperationException {
            TransPatternsBindings cached = transPatterns;
            if (cached == null) {
                synchronized (this) {
                    cached = transPatterns;
                    if (cached == null) {
                        cached = TransPatternsBindings.load(contextClass, loader());
                        transPatterns = cached;
                    }
                }
            }
            return cached;
        }

        SymtabBindings symtab() throws ReflectiveOperationException {
            SymtabBindings cached = symtab;
            if (cached == null) {
                synchronized (this) {
                    cached = symtab;
                    if (cached == null) {
                        cached = SymtabBindings.load(contextClass, loader());
                        symtab = cached;
                    }
                }
            }
            return cached;
        }
    }

    private record TransPatternsBindings(
            Map<String, Enum<?>> targets,
            @Nullable Enum<?> defaultTarget,
            Class<?> transPatternsClass,
            Object transPatternsKey,
            Constructor<?> ctor,
            Field targetField) {

        static TransPatternsBindings load(Class<?> contextClass, @Nullable ClassLoader loader)
                throws ReflectiveOperationException {
            Class<?> targetCls = Class.forName("com.sun.tools.javac.jvm.Target", true, loader);
            Map<String, Enum<?>> targets = Collections.unmodifiableMap(enumMap(targetCls));
            Field defField = findField(targetCls, "DEFAULT");
            Object defRaw = defField != null ? open(defField).get(null) : null;
            Enum<?> defaultTarget = defRaw instanceof Enum<?> e ? e : null;

            Class<?> tpCls = Class.forName("com.sun.tools.javac.comp.TransPatterns", true, loader);
            Object key = Objects.requireNonNull(
                    requireField(tpCls, "transPatternsKey").get(null));
            Constructor<?> ctor = open(tpCls.getDeclaredConstructor(contextClass));
            Field targetField = requireField(tpCls, "target");
            return new TransPatternsBindings(targets, defaultTarget, tpCls, key, ctor, targetField);
        }
    }

    private record SymtabBindings(
            Class<?> symtabClass,
            Object symtabKey,
            Constructor<?> ctor,
            Field javaBase,
            Field noModule,
            Field names,
            Field modules,
            Field modName,
            Field readModules,
            Field requires,
            Field exports,
            Method listNil,
            Method listFrom,
            Method namesFromString,
            Method enterPackage,
            Method pkgComplete,
            Method pkgExists,
            Constructor<?> exportsCtor) {

        static SymtabBindings load(Class<?> contextClass, @Nullable ClassLoader loader)
                throws ReflectiveOperationException {
            Class<?> symtabCls = Class.forName("com.sun.tools.javac.code.Symtab", true, loader);
            Class<?> modSym = Class.forName("com.sun.tools.javac.code.Symbol$ModuleSymbol", true, loader);
            Class<?> pkgSymCls = Class.forName("com.sun.tools.javac.code.Symbol$PackageSymbol", true, loader);
            Class<?> nameCls = Class.forName("com.sun.tools.javac.util.Name", true, loader);
            Class<?> namesCls = Class.forName("com.sun.tools.javac.util.Names", true, loader);
            Class<?> listCls = Class.forName("com.sun.tools.javac.util.List", true, loader);
            Class<?> dirCls = Class.forName("com.sun.tools.javac.code.Directive$ExportsDirective", true, loader);

            Object key =
                    Objects.requireNonNull(requireField(symtabCls, "symtabKey").get(null));
            Constructor<?> ctor = open(symtabCls.getDeclaredConstructor(contextClass));
            return new SymtabBindings(
                    symtabCls,
                    key,
                    ctor,
                    requireField(symtabCls, "java_base"),
                    requireField(symtabCls, "noModule"),
                    requireField(symtabCls, "names"),
                    requireField(symtabCls, "modules"),
                    requireField(modSym, "name"),
                    requireField(modSym, "readModules"),
                    requireField(modSym, "requires"),
                    requireField(modSym, "exports"),
                    requireMethod(listCls, "nil"),
                    requireMethod(listCls, "from", Iterable.class),
                    requireMethod(namesCls, "fromString", String.class),
                    requireMethod(symtabCls, "enterPackage", modSym, nameCls),
                    requireMethod(pkgSymCls, "complete"),
                    requireMethod(pkgSymCls, "exists"),
                    open(dirCls.getDeclaredConstructor(pkgSymCls, listCls)));
        }
    }

    private record LogBindings(
            Method logInstance,
            @Nullable Constructor<?> errorCtor,
            @Nullable Method logError,
            @Nullable Constructor<?> warningCtor,
            @Nullable Method logWarning,
            @Nullable Object noticeKind,
            @Nullable Method printRawLines,
            @Nullable Method flushKind) {

        @SuppressWarnings("EmptyCatch") // partial log bindings degrade gracefully across javac builds
        static @Nullable LogBindings tryLoad(Class<?> contextClass, @Nullable ClassLoader loader) {
            Class<?> logCls;
            Method logInstance;
            try {
                logCls = Class.forName("com.sun.tools.javac.util.Log", true, loader);
                logInstance = open(logCls.getMethod("instance", contextClass));
            } catch (MissingOpensException e) {
                throw e;
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }

            Constructor<?> errorCtor = null;
            Method logError = null;
            try {
                Class<?> errorCls = Class.forName("com.sun.tools.javac.util.JCDiagnostic$Error", true, loader);
                errorCtor = open(errorCls.getDeclaredConstructor(String.class, String.class, Object[].class));
                logError = requireMethod(logCls, "error", errorCls);
            } catch (MissingOpensException e) {
                throw e;
            } catch (ReflectiveOperationException | LinkageError ignored) {
            }

            Constructor<?> warningCtor = null;
            Method logWarning = null;
            try {
                Class<?> warnCls = Class.forName("com.sun.tools.javac.util.JCDiagnostic$Warning", true, loader);
                warningCtor = open(warnCls.getDeclaredConstructor(String.class, String.class, Object[].class));
                logWarning = requireMethod(logCls, "warning", warnCls);
            } catch (MissingOpensException e) {
                throw e;
            } catch (ReflectiveOperationException | LinkageError ignored) {
            }

            Object noticeKind = null;
            Method printRawLines = null;
            Method flushKind = null;
            try {
                Class<?> kindCls = Class.forName("com.sun.tools.javac.util.Log$WriterKind", true, loader);
                noticeKind = requireField(kindCls, "NOTICE").get(null);
                printRawLines = requireMethod(logCls, "printRawLines", kindCls, String.class);
                try {
                    flushKind = requireMethod(logCls, "flush", kindCls);
                } catch (ReflectiveOperationException | LinkageError ignored) {
                }
            } catch (MissingOpensException e) {
                throw e;
            } catch (ReflectiveOperationException | LinkageError ignored) {
            }

            return new LogBindings(
                    logInstance, errorCtor, logError, warningCtor, logWarning, noticeKind, printRawLines, flushKind);
        }
    }

    static final class MissingOpensException extends IllegalStateException {
        MissingOpensException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
