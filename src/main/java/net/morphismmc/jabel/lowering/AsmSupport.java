package net.morphismmc.jabel.lowering;

import java.util.function.UnaryOperator;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Shared ASM bytecode emission and constant-pool rewriting helpers used by bytecode lowerers.
 */
public final class AsmSupport {

    private AsmSupport() {}

    public static int syntheticHelperAccess(boolean isInterface) {
        // Interfaces in Java 8 forbid private methods; public synthetic is valid in Java 8 interface bytecode.
        int visibility = isInterface ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE;
        return visibility | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC;
    }

    public static void pushInt(MethodVisitor mv, int value) {
        if (value >= -1 && value <= 5) {
            mv.visitInsn(Opcodes.ICONST_0 + value);
        } else if (value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE) {
            mv.visitIntInsn(Opcodes.BIPUSH, value);
        } else if (value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) {
            mv.visitIntInsn(Opcodes.SIPUSH, value);
        } else {
            mv.visitLdcInsn(value);
        }
    }

    public static Object rewriteConstant(
            Object value,
            UnaryOperator<Type> typeRewriter,
            UnaryOperator<Handle> handleRewriter,
            UnaryOperator<String> descriptorRewriter) {
        if (value instanceof Type type) {
            return typeRewriter.apply(type);
        }
        if (value instanceof Handle handle) {
            return handleRewriter.apply(handle);
        }
        if (value instanceof ConstantDynamic condy) {
            Object[] args = new Object[condy.getBootstrapMethodArgumentCount()];
            for (int i = 0; i < args.length; i++) {
                args[i] = rewriteConstant(
                        condy.getBootstrapMethodArgument(i), typeRewriter, handleRewriter, descriptorRewriter);
            }
            return new ConstantDynamic(
                    condy.getName(),
                    descriptorRewriter.apply(condy.getDescriptor()),
                    handleRewriter.apply(condy.getBootstrapMethod()),
                    args);
        }
        return value;
    }

    public static Object[] rewriteConstants(
            Object[] values,
            UnaryOperator<Type> typeRewriter,
            UnaryOperator<Handle> handleRewriter,
            UnaryOperator<String> descriptorRewriter) {
        Object[] rewritten = new Object[values.length];
        for (int i = 0; i < values.length; i++) {
            rewritten[i] = rewriteConstant(values[i], typeRewriter, handleRewriter, descriptorRewriter);
        }
        return rewritten;
    }
}
