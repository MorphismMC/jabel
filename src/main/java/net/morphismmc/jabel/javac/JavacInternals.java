package net.morphismmc.jabel.javac;

import com.sun.source.util.JavacTask;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Consumer;
import javax.tools.JavaFileManager;
import net.lenni0451.reflect.Modules;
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

    private final JavacTask task;
    private final Object rawContext;
    private final Bindings bindings;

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

    static <T extends AccessibleObject & Member> T open(T member) {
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

    static void forEachJavacField(Object target, Consumer<Field> consumer) {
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

    static Field requireField(Class<?> owner, String name) throws NoSuchFieldException {
        Field f = findField(owner, name);
        if (f == null) {
            throw new NoSuchFieldException(owner.getName() + "." + name);
        }
        return open(f);
    }

    static @Nullable Field findField(Class<?> owner, String name) {
        for (Class<?> cls = owner; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            try {
                return cls.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // Continue walking superclass hierarchy
            }
        }
        return null;
    }

    static Method requireMethod(Class<?> owner, String name, Class<?>... params) throws NoSuchMethodException {
        for (Class<?> cls = owner; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            try {
                return open(cls.getDeclaredMethod(name, params));
            } catch (NoSuchMethodException ignored) {
                // Continue walking superclass hierarchy
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + name);
    }

    static @Nullable Object getField(Field f, @Nullable Object target) {
        try {
            return f.get(target);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    static void setField(Field f, @Nullable Object target, @Nullable Object value) {
        try {
            f.set(target, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    static @Nullable Object invoke(Method m, @Nullable Object target, @Nullable Object... args) {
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

    static Object newInstance(Constructor<?> ctor, @Nullable Object... args) {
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

    static Map<String, Enum<?>> enumMap(Class<?> enumClass) {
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

    Class<?> contextClass() {
        return bindings.contextClass;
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

    @SuppressWarnings("EmptyCatch")
    // best-effort diagnostic emission across javac builds
    void warn(String message) {
        if (message.isEmpty()) {
            return;
        }
        try {
            Class<?> logCls = loadClass("com.sun.tools.javac.util.Log");
            Object logObj = logInstance(logCls);
            if (logObj == null) {
                return;
            }
            Class<?> warnCls = loadClass("com.sun.tools.javac.util.JCDiagnostic$Warning");
            Constructor<?> ctor = open(warnCls.getDeclaredConstructor(String.class, String.class, Object[].class));
            Method logWarning = requireMethod(logCls, "warning", warnCls);
            Object diag = newInstance(ctor, "compiler", "proc.messager", new Object[] {message});
            invoke(logWarning, logObj, diag);
        } catch (MissingOpensException e) {
            throw e;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
        }
    }

    @SuppressWarnings("EmptyCatch")
    // best-effort notice emission across javac builds
    void note(String message) {
        try {
            Class<?> logCls = loadClass("com.sun.tools.javac.util.Log");
            Object logObj = logInstance(logCls);
            if (logObj == null) {
                return;
            }
            Class<?> kindCls = loadClass("com.sun.tools.javac.util.Log$WriterKind");
            Object notice = requireField(kindCls, "NOTICE").get(null);
            Method printLines = requireMethod(logCls, "printRawLines", kindCls, Object[].class);
            invoke(printLines, logObj, notice, new Object[] {message});
        } catch (MissingOpensException e) {
            throw e;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
        }
    }

    private @Nullable Object logInstance(Class<?> logCls) throws ReflectiveOperationException {
        Method instance = open(logCls.getMethod("instance", bindings.contextClass));
        return invoke(instance, null, rawContext);
    }

    List<Object> liveComponents() {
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
    boolean hookSingleton(Class<?> cls, String keyField, Consumer<Object> patch) {
        try {
            Object key = Objects.requireNonNull(requireField(cls, keyField).get(null));
            Constructor<?> ctor = open(cls.getDeclaredConstructor(bindings.contextClass));
            Map<Object, @Nullable Object> ht = bindings.ht(rawContext);
            Object existing = ht.get(key);
            if (cls.isInstance(existing)) {
                patch.accept(existing);
                return true;
            }
            Object prev = bindings.factoryInterface.isInstance(existing) ? existing : null;
            ClassLoader loader = bindings.loader();
            if (loader == null) {
                loader = JavacInternals.class.getClassLoader();
            }
            Object proxy =
                    Proxy.newProxyInstance(loader, new Class<?>[] {bindings.factoryInterface}, (p, method, args) -> {
                        String name = method.getName();
                        if ("make".equals(name) && args != null && args.length == 1) {
                            Object instance = prev != null
                                    ? invoke(bindings.factoryMake, prev, args[0])
                                    : newInstance(ctor, args[0]);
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
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    Class<?> loadClass(String name) throws ClassNotFoundException {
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
    }

    static final class MissingOpensException extends IllegalStateException {
        MissingOpensException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
