package net.morphismmc.jabel.lowering;

import net.morphismmc.jabel.JabelConfig;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Executes enabled {@link LanguageFeature} ASM visitors in a single pass when a class requires lowering.
 */
public final class BytecodeLoweringPipeline {

    private final List<LanguageFeature> orderedFeatures;

    public BytecodeLoweringPipeline(List<LanguageFeature> features) {
        this.orderedFeatures = features.stream()
                .sorted(Comparator.comparingInt(LanguageFeature::order).thenComparing(LanguageFeature::id))
                .toList();
    }

    public byte[] transform(byte[] classBytes, LoweringContext context) {
        Objects.requireNonNull(classBytes, "classBytes");
        Objects.requireNonNull(context, "context");

        JabelConfig config = context.config();
        ClassMetadata metadata = ClassMetadata.scan(classBytes);
        context.recordKnownClass(metadata.name(), effectiveSuperName(metadata));

        int targetVersion = toAsmClassVersion(config.targetRelease());
        boolean versionNeedsClamp = (metadata.version() & 0xFFFF) > (targetVersion & 0xFFFF);

        List<LanguageFeature> activeForClass = new ArrayList<>();
        for (LanguageFeature feature : orderedFeatures) {
            if (config.isFeatureEnabled(feature) && feature.needsTransformation(metadata, config)) {
                activeForClass.add(feature);
            }
        }

        if (!versionNeedsClamp && activeForClass.isEmpty()) {
            return classBytes;
        }

        ClassWriter writer = new SafeClassWriter(ClassWriter.COMPUTE_FRAMES, context);
        ClassVisitor tail = versionNeedsClamp ? new ClassVersionClampVisitor(targetVersion, writer) : writer;

        ClassVisitor chain = tail;
        for (int i = activeForClass.size() - 1; i >= 0; i--) {
            ClassVisitor next = activeForClass.get(i).createVisitor(chain, metadata, context);
            if (next != null) {
                chain = next;
            }
        }

        ClassReader reader = new ClassReader(classBytes);
        reader.accept(chain, ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static String effectiveSuperName(ClassMetadata metadata) {
        if ("java/lang/Record".equals(metadata.superName())) {
            return "java/lang/Object";
        }
        return metadata.superName();
    }

    public static int toAsmClassVersion(int javaRelease) {
        return switch (javaRelease) {
            case 8 -> Opcodes.V1_8;
            case 9 -> Opcodes.V9;
            case 10 -> Opcodes.V10;
            case 11 -> Opcodes.V11;
            case 12 -> Opcodes.V12;
            case 13 -> Opcodes.V13;
            case 14 -> Opcodes.V14;
            case 15 -> Opcodes.V15;
            case 16 -> Opcodes.V16;
            case 17 -> Opcodes.V17;
            case 21 -> Opcodes.V21;
            case 25 -> Opcodes.V25;
            default -> 44 + javaRelease;
        };
    }

    private static final class ClassVersionClampVisitor extends ClassVisitor {
        private final int maxVersion;

        ClassVersionClampVisitor(int maxVersion, ClassVisitor delegate) {
            super(Opcodes.ASM9, delegate);
            this.maxVersion = maxVersion;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            int clamped = (version & 0xFFFF) > (maxVersion & 0xFFFF) ? maxVersion : version;
            super.visit(clamped, access, name, signature, superName, interfaces);
        }
    }

    private static final class SafeClassWriter extends ClassWriter {
        private final LoweringContext context;

        SafeClassWriter(int flags, LoweringContext context) {
            super(flags);
            this.context = context;
        }

        @Override
        protected String getCommonSuperClass(String type1, String type2) {
            if (type1.equals(type2)) {
                return type1;
            }
            if ("java/lang/Object".equals(type1) || "java/lang/Object".equals(type2)) {
                return "java/lang/Object";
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
                ClassLoader cl = Object.class.getClassLoader();
                Class<?> c1 = Class.forName(type1.replace('/', '.'), false, cl);
                Class<?> c2 = Class.forName(type2.replace('/', '.'), false, cl);
                if (c1.isAssignableFrom(c2)) {
                    return type1;
                }
                if (c2.isAssignableFrom(c1)) {
                    return type2;
                }
                if (c1.isInterface() || c2.isInterface()) {
                    return "java/lang/Object";
                }
                do {
                    c1 = c1.getSuperclass();
                } while (c1 != null && !c1.isAssignableFrom(c2));
                return c1 == null ? "java/lang/Object" : c1.getName().replace('.', '/');
            } catch (Throwable ignored) {
                return "java/lang/Object";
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

        private String superOf(String internalName) {
            String known = context.knownSuperClasses().get(internalName);
            if (known != null) {
                return known;
            }
            try {
                Class<?> cls = Class.forName(internalName.replace('/', '.'), false, Object.class.getClassLoader());
                Class<?> sup = cls.getSuperclass();
                return sup == null ? null : sup.getName().replace('.', '/');
            } catch (Throwable ignored) {
                return null;
            }
        }
    }
}
