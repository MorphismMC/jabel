package net.morphismmc.jabel.lowering;

import java.util.HashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassWriter;

/**
 * {@link ClassWriter} that resolves common superclasses from {@link LoweringContext}'s recorded
 * user hierarchy and classpath fallback before consulting {@link Class#forName}, avoiding loading
 * not-yet-emitted user classes during {@code COMPUTE_FRAMES}.
 */
final class HierarchyAwareClassWriter extends ClassWriter {

    private static final String OBJECT_INTERNAL = "java/lang/Object";

    private final LoweringContext context;

    HierarchyAwareClassWriter(int flags, LoweringContext context) {
        super(flags);
        this.context = context;
    }

    @Override
    protected String getCommonSuperClass(String type1, String type2) {
        if (type1.equals(type2)) {
            return type1;
        }
        if (OBJECT_INTERNAL.equals(type1) || OBJECT_INTERNAL.equals(type2)) {
            return OBJECT_INTERNAL;
        }

        // Walk recorded user hierarchy first so we never attempt Class.forName on uncompiled/unloaded user classes
        Set<String> ancestors1 = collectKnownAncestors(type1);
        String cur = type2;
        while (cur != null) {
            if (ancestors1.contains(cur)) {
                return cur;
            }
            cur = superOf(cur);
        }

        // Fall back to platform classes when both are resolvable JDK types
        try {
            ClassLoader cl = ClassLoader.getPlatformClassLoader();
            Class<?> c1 = Class.forName(type1.replace('/', '.'), false, cl);
            Class<?> c2 = Class.forName(type2.replace('/', '.'), false, cl);
            if (c1.isAssignableFrom(c2)) {
                return type1;
            }
            if (c2.isAssignableFrom(c1)) {
                return type2;
            }
            if (c1.isInterface() || c2.isInterface()) {
                return OBJECT_INTERNAL;
            }
            do {
                c1 = c1.getSuperclass();
            } while (c1 != null && !c1.isAssignableFrom(c2));
            return c1 == null ? OBJECT_INTERNAL : c1.getName().replace('.', '/');
        } catch (Throwable ignored) {
            context.logger()
                    .trace(
                            "Common superclass for ({}, {}) fell back to java/lang/Object ({})",
                            type1,
                            type2,
                            ignored.toString());
            return OBJECT_INTERNAL;
        }
    }

    private Set<String> collectKnownAncestors(String type) {
        Set<String> ancestors = new HashSet<>();
        String cur = type;
        while (cur != null && ancestors.add(cur)) {
            cur = superOf(cur);
        }
        return ancestors;
    }

    private @Nullable String superOf(String internalName) {
        String resolved = context.resolveSuperClass(internalName);
        if (resolved != null) {
            return resolved;
        }
        try {
            Class<?> cls = Class.forName(internalName.replace('/', '.'), false, ClassLoader.getPlatformClassLoader());
            Class<?> sup = cls.getSuperclass();
            return sup == null ? null : sup.getName().replace('.', '/');
        } catch (Throwable ignored) {
            return null;
        }
    }
}
