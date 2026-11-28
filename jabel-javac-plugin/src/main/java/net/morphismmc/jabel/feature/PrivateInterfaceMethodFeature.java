package net.morphismmc.jabel.feature;

import net.morphismmc.jabel.JabelConfig;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LanguageFeature;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.Set;

/**
 * Lowers Java 9 private interface methods ({@code private} and {@code private static}) to Java 8
 * {@code public synthetic} interface methods and updates intra-interface call sites and method handles.
 */
public final class PrivateInterfaceMethodFeature implements LanguageFeature {

    private static final Set<String> FEATURES = Set.of("PRIVATE_INTERFACE_METHODS");

    @Override
    public String id() {
        return "private-interface-methods";
    }

    @Override
    public int introducedIn() {
        return 9;
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }

    @Override
    public boolean needsTransformation(ClassMetadata metadata, JabelConfig config) {
        return metadata.isInterface() && !metadata.privateInterfaceMethods().isEmpty();
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        String owner = metadata.name();
        String prefix = "$jabel$priv$" + Integer.toHexString(owner.hashCode()) + "$";
        Set<ClassMetadata.MethodKey> privateMethods = metadata.privateInterfaceMethods();

        return new ClassVisitor(Opcodes.ASM9, delegate) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                boolean isPrivateMethod = (access & Opcodes.ACC_PRIVATE) != 0
                        && privateMethods.contains(new ClassMetadata.MethodKey(name, descriptor));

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
                    public void visitMethodInsn(int opcode, String callOwner, String callName, String callDesc, boolean isInterface) {
                        if (owner.equals(callOwner)
                                && privateMethods.contains(new ClassMetadata.MethodKey(callName, callDesc))) {
                            int newOpcode = opcode == Opcodes.INVOKESPECIAL ? Opcodes.INVOKEINTERFACE : opcode;
                            super.visitMethodInsn(newOpcode, callOwner, prefix + callName, callDesc, true);
                        } else {
                            super.visitMethodInsn(opcode, callOwner, callName, callDesc, isInterface);
                        }
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String indyName, String indyDesc, Handle bsm, Object... bsmArgs) {
                        Object[] rewritten = new Object[bsmArgs.length];
                        for (int i = 0; i < bsmArgs.length; i++) {
                            rewritten[i] = rewriteConstant(bsmArgs[i]);
                        }
                        super.visitInvokeDynamicInsn(indyName, indyDesc, rewriteHandle(bsm), rewritten);
                    }

                    @Override
                    public void visitLdcInsn(Object value) {
                        super.visitLdcInsn(rewriteConstant(value));
                    }

                    private Object rewriteConstant(Object value) {
                        if (value instanceof Handle h) {
                            return rewriteHandle(h);
                        }
                        if (value instanceof ConstantDynamic cd) {
                            Object[] args = new Object[cd.getBootstrapMethodArgumentCount()];
                            for (int i = 0; i < args.length; i++) {
                                args[i] = rewriteConstant(cd.getBootstrapMethodArgument(i));
                            }
                            return new ConstantDynamic(cd.getName(), cd.getDescriptor(), rewriteHandle(cd.getBootstrapMethod()), args);
                        }
                        return value;
                    }

                    private Handle rewriteHandle(Handle h) {
                        if (owner.equals(h.getOwner())
                                && privateMethods.contains(new ClassMetadata.MethodKey(h.getName(), h.getDesc()))) {
                            int tag = h.getTag() == Opcodes.H_INVOKESPECIAL ? Opcodes.H_INVOKEINTERFACE : h.getTag();
                            return new Handle(tag, h.getOwner(), prefix + h.getName(), h.getDesc(), true);
                        }
                        return h;
                    }
                };
            }
        };
    }
}
