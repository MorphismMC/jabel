package net.morphismmc.jabel.javac;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.lenni0451.reflect.JavaBypass;
import org.jspecify.annotations.Nullable;

/**
 * Low-level reflective access primitives over {@code com.sun.tools.javac.*} internals backed by
 * {@link JavaBypass#TRUSTED_LOOKUP}, without opening any compiler module.
 */
public final class JavacAccess {

    private static final String JAVAC_PREFIX = "com.sun.tools.javac.";
    private static final MethodHandles.Lookup LOOKUP = JavaBypass.TRUSTED_LOOKUP;

    private JavacAccess() {}

    static boolean isJavacClass(Class<?> cls) {
        return cls.getName().startsWith(JAVAC_PREFIX);
    }

    static void forEachJavacField(Object target, Consumer<Field> consumer) {
        for (Class<?> cls = target.getClass(); cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            if (isJavacClass(cls)) {
                for (Field f : cls.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers())) {
                        consumer.accept(f);
                    }
                }
            }
        }
    }

    public static MethodHandle getter(Class<?> owner, String name) throws NoSuchFieldException {
        return unreflectGetter(findField(owner, name));
    }

    static MethodHandle setter(Class<?> owner, String name) throws NoSuchFieldException {
        return unreflectSetter(findField(owner, name));
    }

    public static MethodHandle method(Class<?> owner, String name, Class<?>... params) throws NoSuchMethodException {
        Method found = null;
        for (Class<?> cls = owner; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            try {
                found = cls.getDeclaredMethod(name, params);
                break;
            } catch (NoSuchMethodException ignored) {
                // Continue walking superclass hierarchy
            }
        }
        if (found == null) {
            try {
                found = owner.getMethod(name, params);
            } catch (NoSuchMethodException ignored) {
                throw new NoSuchMethodException(owner.getName() + "." + name);
            }
        }
        try {
            return JavaBypass.TRUSTED_LOOKUP.unreflect(found).asFixedArity();
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    public static MethodHandle constructor(Class<?> owner, Class<?>... params) throws NoSuchMethodException {
        Constructor<?> ctor = owner.getDeclaredConstructor(params);
        try {
            return JavaBypass.TRUSTED_LOOKUP.unreflectConstructor(ctor).asFixedArity();
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    static @Nullable Object get(Field f, @Nullable Object target) {
        MethodHandle handle = unreflectGetter(f);
        return Modifier.isStatic(f.getModifiers()) ? invoke(handle) : invoke(handle, target);
    }

    static void set(Field f, @Nullable Object target, @Nullable Object value) {
        MethodHandle handle = unreflectSetter(f);
        if (Modifier.isStatic(f.getModifiers())) {
            invoke(handle, value);
        } else {
            invoke(handle, target, value);
        }
    }

    public static @Nullable Object invoke(MethodHandle handle, @Nullable Object... args) {
        try {
            return handle.invokeWithArguments(args);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    static Map<String, Enum<?>> enumMap(Class<?> enumClass) {
        Object[] constants = enumClass.getEnumConstants();
        if (constants == null) {
            throw new IllegalStateException("Not an enum class: " + enumClass.getName());
        }
        Map<String, Enum<?>> map = new HashMap<>(constants.length * 2);
        for (Object constant : constants) {
            Enum<?> e = (Enum<?>) constant;
            map.put(e.name(), e);
        }
        return Collections.unmodifiableMap(map);
    }

    private static Field findField(Class<?> owner, String name) throws NoSuchFieldException {
        for (Class<?> cls = owner; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            try {
                return cls.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // Continue walking superclass hierarchy
            }
        }
        throw new NoSuchFieldException(owner.getName() + "." + name);
    }

    private static MethodHandle unreflectGetter(Field f) {
        try {
            return LOOKUP.unreflectGetter(f);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static MethodHandle unreflectSetter(Field f) {
        try {
            return LOOKUP.unreflectSetter(f);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
