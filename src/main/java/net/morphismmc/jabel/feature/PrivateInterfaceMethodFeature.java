package net.morphismmc.jabel.feature;

import java.util.LinkedHashSet;
import java.util.Set;
import net.morphismmc.jabel.lowering.BytecodeLowerer;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Lowers Java 9 private interface methods ({@code private} and {@code private static}) to Java 8
 * {@code public synthetic} interface methods and updates intra-interface call sites and method handles.
 */
final class PrivateInterfaceMethodFeature implements LanguageFeature, BytecodeLowerer {

    private record MethodKey(String name, String descriptor) {}

    private static final Set<String> FEATURES = Set.of("PRIVATE_INTERFACE_METHODS");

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
        if (!metadata.isInterface()) {
            return false;
        }
        for (ClassMetadata.MethodHeader m : metadata.methods()) {
            if ((m.access() & Opcodes.ACC_PRIVATE) != 0 && !"<clinit>".equals(m.name())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        Set<MethodKey> privateMethods = new LinkedHashSet<>();
        for (ClassMetadata.MethodHeader m : metadata.methods()) {
            if ((m.access() & Opcodes.ACC_PRIVATE) != 0 && !"<clinit>".equals(m.name())) {
                privateMethods.add(new MethodKey(m.name(), m.descriptor()));
            }
        }
        context.logger()
                .trace(
                        "PrivateInterfaceMethodFeature: promoting {} private method(s) in {}",
                        privateMethods.size(),
                        metadata.name());
        return new PrivateInterfaceMethodClassVisitor(delegate, metadata.name(), privateMethods);
    }

    private static final class PrivateInterfaceMethodClassVisitor extends ClassVisitor {

        private final String owner;
        private final String prefix;
        private final Set<MethodKey> privateMethods;

        PrivateInterfaceMethodClassVisitor(ClassVisitor delegate, String owner, Set<MethodKey> privateMethods) {
            super(Opcodes.ASM9, delegate);
            this.owner = owner;
            this.prefix = "$jabel$priv$" + Integer.toHexString(owner.hashCode()) + "$";
            this.privateMethods = privateMethods;
        }

        @Override
        public @Nullable MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String @Nullable [] exceptions) {
            boolean isPrivateMethod =
                    (access & Opcodes.ACC_PRIVATE) != 0 && privateMethods.contains(new MethodKey(name, descriptor));

            int newAccess = isPrivateMethod
                    ? (access & ~Opcodes.ACC_PRIVATE) | Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC
                    : access;
            String newName = isPrivateMethod ? prefix + name : name;

            MethodVisitor mv = super.visitMethod(newAccess, newName, descriptor, signature, exceptions);
            if (mv == null) {
                return null;
            }
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitMethodInsn(
                        int opcode, String callOwner, String callName, String callDesc, boolean isInterface) {
                    if (owner.equals(callOwner) && privateMethods.contains(new MethodKey(callName, callDesc))) {
                        int newOpcode = opcode == Opcodes.INVOKESPECIAL ? Opcodes.INVOKEINTERFACE : opcode;
                        super.visitMethodInsn(newOpcode, callOwner, prefix + callName, callDesc, true);
                    } else {
                        super.visitMethodInsn(opcode, callOwner, callName, callDesc, isInterface);
                    }
                }

                @Override
                public void visitInvokeDynamicInsn(String indyName, String indyDesc, Handle bsm, Object... bsmArgs) {
                    super.visitInvokeDynamicInsn(indyName, indyDesc, rewriteHandle(bsm), rewriteConstants(bsmArgs));
                }

                @Override
                public void visitLdcInsn(Object value) {
                    super.visitLdcInsn(rewriteConstant(value));
                }
            };
        }

        private Handle rewriteHandle(Handle h) {
            if (owner.equals(h.getOwner()) && privateMethods.contains(new MethodKey(h.getName(), h.getDesc()))) {
                int tag = h.getTag() == Opcodes.H_INVOKESPECIAL ? Opcodes.H_INVOKEINTERFACE : h.getTag();
                return new Handle(tag, h.getOwner(), prefix + h.getName(), h.getDesc(), true);
            }
            return h;
        }

        private Object[] rewriteConstants(Object[] values) {
            Object[] rewritten = new Object[values.length];
            for (int i = 0; i < values.length; i++) {
                rewritten[i] = rewriteConstant(values[i]);
            }
            return rewritten;
        }

        private Object rewriteConstant(Object value) {
            if (value instanceof Handle handle) {
                return rewriteHandle(handle);
            }
            if (value instanceof ConstantDynamic condy) {
                Object[] args = new Object[condy.getBootstrapMethodArgumentCount()];
                for (int i = 0; i < args.length; i++) {
                    args[i] = rewriteConstant(condy.getBootstrapMethodArgument(i));
                }
                return new ConstantDynamic(
                        condy.getName(), condy.getDescriptor(), rewriteHandle(condy.getBootstrapMethod()), args);
            }
            return value;
        }
    }
}
