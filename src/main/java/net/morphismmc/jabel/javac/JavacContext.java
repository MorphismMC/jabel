package net.morphismmc.jabel.javac;

import com.sun.source.util.JavacTask;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import javax.tools.JavaFileManager;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

/**
 * Per-compilation wrapper over {@code com.sun.tools.javac.util.Context} with
 * {@link ClassValue}-cached core bindings, {@code Source.Feature} handles, file-manager
 * replacement, and lazy {@code Context$Factory} singleton hooks.
 */
@ApiStatus.Internal
public final class JavacContext {

    private static final String CONTEXT_CLASS = "com.sun.tools.javac.util.Context";
    private static final ClassValue<Bindings> BINDINGS = new ClassValue<>() {
        @Override
        protected Bindings computeValue(Class<?> contextClass) {
            return new Bindings(contextClass);
        }
    };

    private final JavacTask task;
    private final Object rawContext;
    private final Bindings bindings;

    private JavacContext(JavacTask task, Object rawContext, Bindings bindings) {
        this.task = task;
        this.rawContext = rawContext;
        this.bindings = bindings;
    }

    static JavacContext of(JavacTask task) {
        try {
            MethodHandle getContext = JavacAccess.method(task.getClass(), "getContext");
            Object rawContext = Objects.requireNonNull(
                    JavacAccess.invoke(getContext, task), "BasicJavacTask.getContext() returned null");
            return new JavacContext(task, rawContext, BINDINGS.get(findContextBaseClass(rawContext.getClass())));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(
                    "JavacTask exposes no getContext(): " + task.getClass().getName(), e);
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

    public Class<?> contextClass() {
        return bindings.contextClass;
    }

    @Nullable
    ClassLoader classLoader() {
        return bindings.loader();
    }

    public Object rawContext() {
        return rawContext;
    }

    @Nullable
    String targetName() {
        MethodHandle targetInstance = bindings.targetInstance;
        if (targetInstance == null) {
            return null;
        }
        try {
            Object value = JavacAccess.invoke(targetInstance, rawContext);
            return value instanceof Enum<?> e ? e.name() : (value != null ? value.toString() : null);
        } catch (LinkageError e) {
            return null;
        }
    }

    Map<String, FeatureHandle> features() {
        return bindings.features;
    }

    JavaFileManager fileManager() {
        return (JavaFileManager) Objects.requireNonNull(
                JavacAccess.invoke(bindings.contextGet, rawContext, JavaFileManager.class),
                "javac Context returned no JavaFileManager");
    }

    void replaceFileManager(JavaFileManager original, JavaFileManager replacement) {
        Object key = Objects.requireNonNull(JavacAccess.invoke(bindings.contextKey, rawContext, JavaFileManager.class));
        bindings.ht(rawContext).put(key, replacement);
        for (Object component : liveComponents()) {
            replaceFileManagerFields(component, original, replacement);
        }
        if (JavacAccess.isJavacClass(task.getClass())) {
            replaceFileManagerFields(task, original, replacement);
        }
    }

    @SuppressWarnings("ReferenceEquality") // identity check matches fields holding the exact original instance
    private static void replaceFileManagerFields(Object target, JavaFileManager original, JavaFileManager replacement) {
        JavacAccess.forEachJavacField(target, f -> {
            if (JavaFileManager.class.isAssignableFrom(f.getType())) {
                if (JavacAccess.get(f, target) == original && f.getType().isInstance(replacement)) {
                    JavacAccess.set(f, target, replacement);
                }
            }
        });
    }

    List<Object> liveComponents() {
        Map<Object, @Nullable Object> ht = bindings.ht(rawContext);
        List<Object> list = new ArrayList<>(ht.size());
        for (Object v : ht.values()) {
            if (v != null && !bindings.factoryInterface.isInstance(v) && JavacAccess.isJavacClass(v.getClass())) {
                list.add(v);
            }
        }
        return list;
    }

    @SuppressWarnings("ReferenceEquality") // proxy == args[0] is standard Object.equals identity semantics
    void hookSingleton(Class<?> cls, Object key, MethodHandle ctor, Consumer<Object> patch) {
        Map<Object, @Nullable Object> ht = bindings.ht(rawContext);
        Object existing = ht.get(key);
        if (cls.isInstance(existing)) {
            patch.accept(existing);
            return;
        }
        Object prev = bindings.factoryInterface.isInstance(existing) ? existing : null;
        ClassLoader loader = bindings.loader();
        if (loader == null) {
            loader = JavacContext.class.getClassLoader();
        }
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {bindings.factoryInterface}, (p, method, args) -> {
            String name = method.getName();
            if ("make".equals(name) && args != null && args.length == 1) {
                Object instance = prev != null
                        ? JavacAccess.invoke(bindings.factoryMake, prev, args[0])
                        : JavacAccess.invoke(ctor, args[0]);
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

    /**
     * Pre-bound handle to a single {@code Source.Feature} enum constant.
     */
    static final class FeatureHandle {

        private final Enum<?> raw;
        private final MethodHandle minLevelGetter;
        private final MethodHandle minLevelSetter;
        private final Map<String, Enum<?>> sources;
        private final int @Nullable [] previewSwitchMap;

        private FeatureHandle(
                Enum<?> raw,
                MethodHandle minLevelGetter,
                MethodHandle minLevelSetter,
                Map<String, Enum<?>> sources,
                int @Nullable [] previewSwitchMap) {
            this.raw = raw;
            this.minLevelGetter = minLevelGetter;
            this.minLevelSetter = minLevelSetter;
            this.sources = sources;
            this.previewSwitchMap = previewSwitchMap;
        }

        String minLevel() {
            Object level = JavacAccess.invoke(minLevelGetter, raw);
            return level instanceof Enum<?> s ? s.name() : String.valueOf(level);
        }

        void setMinLevel(String sourceName) {
            Enum<?> source = sources.get(sourceName);
            if (source == null) {
                throw new IllegalStateException("No javac Source constant named " + sourceName);
            }
            JavacAccess.invoke(minLevelSetter, raw, source);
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
        final MethodHandle contextGet;
        final MethodHandle contextKey;
        final MethodHandle contextHt;
        final MethodHandle factoryMake;
        final @Nullable MethodHandle targetInstance;
        final Map<String, FeatureHandle> features;

        Bindings(Class<?> contextClass) {
            this.contextClass = contextClass;
            ClassLoader loader = contextClass.getClassLoader();
            try {
                this.factoryInterface = Class.forName("com.sun.tools.javac.util.Context$Factory", true, loader);
                this.contextGet = JavacAccess.method(contextClass, "get", Class.class);
                this.contextKey = JavacAccess.method(contextClass, "key", Class.class);
                this.contextHt = JavacAccess.getter(contextClass, "ht");
                this.factoryMake = JavacAccess.method(factoryInterface, "make", contextClass);
                this.targetInstance = tryLoadTargetInstance(contextClass, loader);
                this.features = loadFeatures(loader);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to bind javac Context for " + contextClass.getName(), e);
            }
        }

        private static @Nullable MethodHandle tryLoadTargetInstance(
                Class<?> contextClass, @Nullable ClassLoader loader) {
            try {
                Class<?> targetCls = Class.forName("com.sun.tools.javac.jvm.Target", true, loader);
                return JavacAccess.method(targetCls, "instance", contextClass);
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
        }

        private static Map<String, FeatureHandle> loadFeatures(@Nullable ClassLoader loader)
                throws ReflectiveOperationException {
            Class<?> sourceClass = Class.forName("com.sun.tools.javac.code.Source", true, loader);
            Class<?> featureClass = Class.forName("com.sun.tools.javac.code.Source$Feature", true, loader);
            MethodHandle minLevelGetter = JavacAccess.getter(featureClass, "minLevel");
            MethodHandle minLevelSetter = JavacAccess.setter(featureClass, "minLevel");
            Map<String, Enum<?>> sources = JavacAccess.enumMap(sourceClass);
            int[] switchMap = tryLoadPreviewSwitchMap(loader);
            Map<String, FeatureHandle> handles = new HashMap<>();
            for (Map.Entry<String, Enum<?>> entry :
                    JavacAccess.enumMap(featureClass).entrySet()) {
                handles.put(
                        entry.getKey(),
                        new FeatureHandle(entry.getValue(), minLevelGetter, minLevelSetter, sources, switchMap));
            }
            return Map.copyOf(handles);
        }

        private static int @Nullable [] tryLoadPreviewSwitchMap(@Nullable ClassLoader loader) {
            try {
                Class<?> cls = Class.forName("com.sun.tools.javac.code.Preview$1", true, loader);
                Object raw = JavacAccess.invoke(
                        JavacAccess.getter(cls, "$SwitchMap$com$sun$tools$javac$code$Source$Feature"));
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
            return (Map<Object, @Nullable Object>) Objects.requireNonNull(JavacAccess.invoke(contextHt, rawContext));
        }
    }
}
