package net.morphismmc.jabel.feature;

import net.morphismmc.jabel.JabelConfig;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LanguageFeature;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.Set;

/**
 * Enables Java 25 compact source files and flexible {@code main} entry points (JEP 512)
 * by synthesizing a standard Java 8 {@code public static void main(String[])} bridge or
 * promoting non-public {@code static void main(String[])} declarations.
 */
public final class CompactMainFeature implements LanguageFeature {

    private static final String MAIN_NAME = "main";
    private static final String MAIN_ARGS_DESC = "([Ljava/lang/String;)V";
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
    public String id() {
        return "compact-main";
    }

    @Override
    public int introducedIn() {
        return 25;
    }

    @Override
    public int order() {
        return 500;
    }

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }

    @Override
    public boolean needsTransformation(ClassMetadata metadata, JabelConfig config) {
        return resolveAction(metadata) != Action.NONE;
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        Action action = resolveAction(metadata);
        return switch (action) {
            case NONE -> delegate;
            case WARN_SIGNATURE_COLLISION -> {
                context.reportWarning("[jabel] Possible entry point in '"
                        + metadata.name().replace('/', '.')
                        + "' cannot be adapted due to a signature collision with main(String[]); "
                        + "it cannot be used as an entry point on a JVM below Java 25.");
                yield delegate;
            }
            case WARN_NO_DEFAULT_CONSTRUCTOR -> {
                context.reportWarning("[jabel] Possible entry point in '"
                        + metadata.name().replace('/', '.')
                        + "' cannot be adapted because no instantiable no-arg constructor was found; "
                        + "it cannot be used as an entry point on a JVM below Java 25.");
                yield delegate;
            }
            case PROMOTE_STATIC_MAIN_ARGS, BRIDGE_STATIC_MAIN, BRIDGE_INSTANCE_MAIN ->
                    new CompactMainClassVisitor(delegate, metadata.name(), action);
        };
    }

    private static Action resolveAction(ClassMetadata metadata) {
        if ((metadata.access() & (Opcodes.ACC_INTERFACE | Opcodes.ACC_ANNOTATION)) != 0) {
            return Action.NONE;
        }
        int staticArgs = metadata.staticMainArgsAccess();
        int instanceArgs = metadata.instanceMainArgsAccess();
        int staticNoArgs = metadata.staticMainNoArgsAccess();
        int instanceNoArgs = metadata.instanceMainNoArgsAccess();

        boolean hasNonPrivateStaticNoArgs = staticNoArgs != -1 && (staticNoArgs & Opcodes.ACC_PRIVATE) == 0;
        boolean hasNonPrivateInstanceNoArgs = instanceNoArgs != -1 && (instanceNoArgs & Opcodes.ACC_PRIVATE) == 0;

        if (staticArgs != -1) {
            if ((staticArgs & Opcodes.ACC_PRIVATE) == 0) {
                return (staticArgs & Opcodes.ACC_PUBLIC) != 0 ? Action.NONE : Action.PROMOTE_STATIC_MAIN_ARGS;
            }
            return (hasNonPrivateStaticNoArgs || hasNonPrivateInstanceNoArgs)
                    ? Action.WARN_SIGNATURE_COLLISION
                    : Action.NONE;
        }

        if (instanceArgs != -1) {
            if ((instanceArgs & Opcodes.ACC_PRIVATE) == 0) {
                return Action.WARN_SIGNATURE_COLLISION;
            }
            return (hasNonPrivateStaticNoArgs || hasNonPrivateInstanceNoArgs)
                    ? Action.WARN_SIGNATURE_COLLISION
                    : Action.NONE;
        }

        if (hasNonPrivateStaticNoArgs) {
            return Action.BRIDGE_STATIC_MAIN;
        }
        if (hasNonPrivateInstanceNoArgs) {
            if ((metadata.access() & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_ENUM)) == 0
                    && metadata.hasNonPrivateNoArgConstructor()) {
                return Action.BRIDGE_INSTANCE_MAIN;
            }
            return Action.WARN_NO_DEFAULT_CONSTRUCTOR;
        }
        return Action.NONE;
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
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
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
            MethodVisitor mv = cv.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    MAIN_NAME,
                    MAIN_ARGS_DESC,
                    null,
                    null
            );
            if (mv != null) {
                mv.visitCode();
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, ownerInternalName, MAIN_NAME, "()V", false);
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(0, 1);
                mv.visitEnd();
            }
        }

        private void emitInstanceBridge() {
            MethodVisitor mv = cv.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    MAIN_NAME,
                    MAIN_ARGS_DESC,
                    null,
                    null
            );
            if (mv != null) {
                mv.visitCode();
                mv.visitTypeInsn(Opcodes.NEW, ownerInternalName);
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, ownerInternalName, "<init>", "()V", false);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ownerInternalName, MAIN_NAME, "()V", false);
                mv.visitInsn(Opcodes.RETURN);
                mv.visitMaxs(2, 1);
                mv.visitEnd();
            }
        }
    }
}
