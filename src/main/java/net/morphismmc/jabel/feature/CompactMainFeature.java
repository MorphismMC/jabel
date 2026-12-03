package net.morphismmc.jabel.feature;

import java.util.Set;
import net.morphismmc.jabel.lowering.BytecodeLowerer;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Enables Java 25 compact source files and flexible {@code main} entry points (JEP 512)
 * by synthesizing a standard Java 8 {@code public static void main(String[])} bridge or
 * promoting non-public {@code static void main(String[])} declarations.
 */
final class CompactMainFeature implements LanguageFeature, BytecodeLowerer {

    private static final int ABSENT = -1;
    private static final String MAIN_NAME = "main";
    private static final String MAIN_ARGS_DESC = "([Ljava/lang/String;)V";
    private static final String NO_ARGS_DESC = "()V";
    private static final Set<String> FEATURES = Set.of("IMPLICIT_CLASSES");

    private enum Action {
        NONE,
        PROMOTE_STATIC_MAIN_ARGS,
        BRIDGE_STATIC_MAIN,
        BRIDGE_INSTANCE_MAIN,
        WARN_SIGNATURE_COLLISION,
        WARN_NO_DEFAULT_CONSTRUCTOR
    }

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }

    @Override
    public BytecodeLowerer lowerer() {
        return this;
    }

    @Override
    public boolean needsLowering(ClassMetadata metadata, LoweringContext context) {
        return resolveAction(metadata) != Action.NONE;
    }

    @Override
    public @Nullable ClassVisitor createVisitor(
            ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        Action action = resolveAction(metadata);
        return switch (action) {
            case NONE -> null;
            case WARN_SIGNATURE_COLLISION -> {
                context.logger()
                        .warn(
                                "Possible entry point in '{}' cannot be adapted due to a signature collision with"
                                        + " main(String[]); it cannot be used as an entry point on a JVM below Java"
                                        + " 25.",
                                metadata.name().replace('/', '.'));
                yield null;
            }
            case WARN_NO_DEFAULT_CONSTRUCTOR -> {
                context.logger()
                        .warn(
                                "Possible entry point in '{}' cannot be adapted because no instantiable no-arg"
                                        + " constructor was found; it cannot be used as an entry point on a JVM below"
                                        + " Java 25.",
                                metadata.name().replace('/', '.'));
                yield null;
            }
            case PROMOTE_STATIC_MAIN_ARGS, BRIDGE_STATIC_MAIN, BRIDGE_INSTANCE_MAIN -> {
                context.logger().trace("CompactMainFeature: {} on {}", action, metadata.name());
                yield new CompactMainClassVisitor(delegate, metadata.name(), action);
            }
        };
    }

    private static Action resolveAction(ClassMetadata metadata) {
        if ((metadata.access() & (Opcodes.ACC_INTERFACE | Opcodes.ACC_ANNOTATION)) != 0) {
            return Action.NONE;
        }
        int staticArgsAccess = ABSENT;
        int instanceArgsAccess = ABSENT;
        int staticNoArgsAccess = ABSENT;
        int instanceNoArgsAccess = ABSENT;
        boolean hasNonPrivateNoArgConstructor = false;

        for (ClassMetadata.MethodHeader method : metadata.methods()) {
            int acc = method.access();
            String name = method.name();
            String desc = method.descriptor();
            if (MAIN_NAME.equals(name)) {
                boolean isStatic = (acc & Opcodes.ACC_STATIC) != 0;
                if (MAIN_ARGS_DESC.equals(desc)) {
                    if (isStatic && staticArgsAccess == ABSENT) {
                        staticArgsAccess = acc;
                    } else if (!isStatic && instanceArgsAccess == ABSENT) {
                        instanceArgsAccess = acc;
                    }
                } else if (NO_ARGS_DESC.equals(desc)) {
                    if (isStatic && staticNoArgsAccess == ABSENT) {
                        staticNoArgsAccess = acc;
                    } else if (!isStatic && instanceNoArgsAccess == ABSENT) {
                        instanceNoArgsAccess = acc;
                    }
                }
            } else if ("<init>".equals(name) && NO_ARGS_DESC.equals(desc) && (acc & Opcodes.ACC_PRIVATE) == 0) {
                hasNonPrivateNoArgConstructor = true;
            }
        }

        boolean nonPrivateStaticNoArgs = isNonPrivate(staticNoArgsAccess);
        boolean nonPrivateInstanceNoArgs = isNonPrivate(instanceNoArgsAccess);

        if (staticArgsAccess != ABSENT) {
            if (isNonPrivate(staticArgsAccess)) {
                return (staticArgsAccess & Opcodes.ACC_PUBLIC) != 0 ? Action.NONE : Action.PROMOTE_STATIC_MAIN_ARGS;
            }
            return (nonPrivateStaticNoArgs || nonPrivateInstanceNoArgs) ? Action.WARN_SIGNATURE_COLLISION : Action.NONE;
        }

        if (instanceArgsAccess != ABSENT) {
            if (isNonPrivate(instanceArgsAccess)) {
                return Action.WARN_SIGNATURE_COLLISION;
            }
            return (nonPrivateStaticNoArgs || nonPrivateInstanceNoArgs) ? Action.WARN_SIGNATURE_COLLISION : Action.NONE;
        }

        if (nonPrivateStaticNoArgs) {
            return Action.BRIDGE_STATIC_MAIN;
        }
        if (nonPrivateInstanceNoArgs) {
            if ((metadata.access() & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_ENUM)) == 0 && hasNonPrivateNoArgConstructor) {
                return Action.BRIDGE_INSTANCE_MAIN;
            }
            return Action.WARN_NO_DEFAULT_CONSTRUCTOR;
        }
        return Action.NONE;
    }

    private static boolean isNonPrivate(int access) {
        return access != ABSENT && (access & Opcodes.ACC_PRIVATE) == 0;
    }

    private static final class CompactMainClassVisitor extends ClassVisitor {

        private final String ownerInternalName;
        private final Action action;

        CompactMainClassVisitor(ClassVisitor delegate, String ownerInternalName, Action action) {
            super(Opcodes.ASM9, delegate);
            this.ownerInternalName = ownerInternalName;
            this.action = action;
        }

        @Override
        public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String @Nullable [] exceptions) {
            if (action == Action.PROMOTE_STATIC_MAIN_ARGS
                    && MAIN_NAME.equals(name)
                    && MAIN_ARGS_DESC.equals(descriptor)
                    && (access & Opcodes.ACC_STATIC) != 0) {
                int promoted = (access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
                return super.visitMethod(promoted, name, descriptor, signature, exceptions);
            }
            return super.visitMethod(access, name, descriptor, signature, exceptions);
        }

        @Override
        public void visitEnd() {
            if (action == Action.BRIDGE_STATIC_MAIN) {
                emitStaticBridge();
            } else if (action == Action.BRIDGE_INSTANCE_MAIN) {
                emitInstanceBridge();
            }
            super.visitEnd();
        }

        private void emitStaticBridge() {
            MethodVisitor mv =
                    cv.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, MAIN_NAME, MAIN_ARGS_DESC, null, null);
            if (mv != null) {
                mv.visitCode();
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, ownerInternalName, MAIN_NAME, NO_ARGS_DESC, false);
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(0, 1);
                mv.visitEnd();
            }
        }

        private void emitInstanceBridge() {
            MethodVisitor mv =
                    cv.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, MAIN_NAME, MAIN_ARGS_DESC, null, null);
            if (mv != null) {
                mv.visitCode();
                mv.visitTypeInsn(Opcodes.NEW, ownerInternalName);
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, ownerInternalName, "<init>", NO_ARGS_DESC, false);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ownerInternalName, MAIN_NAME, NO_ARGS_DESC, false);
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(2, 1);
                mv.visitEnd();
            }
        }
    }
}
