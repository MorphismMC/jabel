package net.morphismmc.jabel.feature.pattern;

import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Emits self-contained Java 8 synthetic helper methods ({@code $jabel$exact$*}) replacing
 * Java 25 {@code java/lang/runtime/ExactConversionsSupport} invocations.
 */
final class ExactConversionEmitter {

    static final String HELPER_PREFIX = "$jabel$exact$";

    private final ClassVisitor cv;
    private final String ownerInternalName;
    private final boolean isInterface;
    private boolean needsNegZeroFloat;
    private boolean needsNegZeroDouble;

    ExactConversionEmitter(ClassVisitor cv, String ownerInternalName, boolean isInterface) {
        this.cv = cv;
        this.ownerInternalName = ownerInternalName;
        this.isInterface = isInterface;
    }

    void emitAll(Map<String, String> requestedHelpers) {
        for (Map.Entry<String, String> entry : requestedHelpers.entrySet()) {
            emitExactConversionHelper(entry.getKey(), entry.getValue());
        }
        if (needsNegZeroFloat) {
            emitNegZeroHelper(false);
        }
        if (needsNegZeroDouble) {
            emitNegZeroHelper(true);
        }
    }

    private void emitExactConversionHelper(String methodName, String descriptor) {
        MethodVisitor mv = cv.visitMethod(helperAccess(), HELPER_PREFIX + methodName, descriptor, null, null);
        if (mv == null) {
            return;
        }
        mv.visitCode();

        switch (methodName) {
            case "isIntToByteExact" -> emitIntRoundTrip(mv, Opcodes.I2B, 0);
            case "isIntToShortExact" -> emitIntRoundTrip(mv, Opcodes.I2S, 0);
            case "isIntToCharExact" -> emitIntRoundTrip(mv, Opcodes.I2C, 0);
            case "isIntToFloatExact" -> emitIntRoundTrip(mv, Opcodes.I2F, Opcodes.F2I);
            case "isLongToByteExact" -> emitLongRoundTrip(mv, Opcodes.I2B, 0);
            case "isLongToShortExact" -> emitLongRoundTrip(mv, Opcodes.I2S, 0);
            case "isLongToCharExact" -> emitLongRoundTrip(mv, Opcodes.I2C, 0);
            case "isLongToIntExact" -> emitLongRoundTrip(mv, 0, 0);
            case "isLongToFloatExact" -> emitLongRoundTrip(mv, Opcodes.L2F, Opcodes.F2L);
            case "isLongToDoubleExact" -> emitLongRoundTrip(mv, Opcodes.L2D, Opcodes.D2L);
            case "isFloatToByteExact" -> emitFloatToIntegralExact(mv, Opcodes.F2I, Opcodes.I2B, Opcodes.I2F, null);
            case "isFloatToShortExact" -> emitFloatToIntegralExact(mv, Opcodes.F2I, Opcodes.I2S, Opcodes.I2F, null);
            case "isFloatToCharExact" -> emitFloatToIntegralExact(mv, Opcodes.F2I, Opcodes.I2C, Opcodes.I2F, null);
            case "isFloatToIntExact" -> emitFloatToIntegralExact(mv, Opcodes.F2I, 0, Opcodes.I2F, 0x1.0p31f);
            case "isFloatToLongExact" -> emitFloatToIntegralExact(mv, Opcodes.F2L, 0, Opcodes.L2F, 0x1.0p63f);
            case "isDoubleToByteExact" -> emitDoubleToIntegralExact(mv, Opcodes.D2I, Opcodes.I2B, Opcodes.I2D, null);
            case "isDoubleToShortExact" -> emitDoubleToIntegralExact(mv, Opcodes.D2I, Opcodes.I2S, Opcodes.I2D, null);
            case "isDoubleToCharExact" -> emitDoubleToIntegralExact(mv, Opcodes.D2I, Opcodes.I2C, Opcodes.I2D, null);
            case "isDoubleToIntExact" -> emitDoubleToIntegralExact(mv, Opcodes.D2I, 0, Opcodes.I2D, null);
            case "isDoubleToLongExact" -> emitDoubleToIntegralExact(mv, Opcodes.D2L, 0, Opcodes.L2D, 0x1.0p63d);
            case "isDoubleToFloatExact" -> emitDoubleToFloatExact(mv);
            default -> throw new IllegalStateException("Unsupported ExactConversionsSupport method: " + methodName);
        }

        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitIntRoundTrip(MethodVisitor mv, int toOpcode, int backOpcode) {
        Label fail = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitVarInsn(Opcodes.ILOAD, 0);
        mv.visitInsn(toOpcode);
        if (backOpcode != 0) {
            mv.visitInsn(backOpcode);
        }
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, fail);
        if (backOpcode != 0) {
            mv.visitVarInsn(Opcodes.ILOAD, 0);
            mv.visitLdcInsn(Integer.MAX_VALUE);
            mv.visitJumpInsn(Opcodes.IF_ICMPEQ, fail);
        }
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(fail);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
    }

    private static void emitLongRoundTrip(MethodVisitor mv, int narrowOrToFpOpcode, int backToLongOpcode) {
        Label fail = new Label();
        mv.visitVarInsn(Opcodes.LLOAD, 0);
        mv.visitVarInsn(Opcodes.LLOAD, 0);
        if (backToLongOpcode == 0) {
            mv.visitInsn(Opcodes.L2I);
            if (narrowOrToFpOpcode != 0) {
                mv.visitInsn(narrowOrToFpOpcode);
            }
            mv.visitInsn(Opcodes.I2L);
        } else {
            mv.visitInsn(narrowOrToFpOpcode);
            mv.visitInsn(backToLongOpcode);
        }
        mv.visitInsn(Opcodes.LCMP);
        mv.visitJumpInsn(Opcodes.IFNE, fail);
        if (backToLongOpcode != 0) {
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitLdcInsn(Long.MAX_VALUE);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFEQ, fail);
        }
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(fail);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
    }

    private void emitFloatToIntegralExact(
            MethodVisitor mv, int toIntOrLong, int narrowOpcode, int backToFloat, @Nullable Float overflowThreshold) {
        needsNegZeroFloat = true;
        Label fail = new Label();
        mv.visitVarInsn(Opcodes.FLOAD, 0);
        mv.visitVarInsn(Opcodes.FLOAD, 0);
        mv.visitInsn(toIntOrLong);
        if (narrowOpcode != 0) {
            mv.visitInsn(narrowOpcode);
        }
        mv.visitInsn(backToFloat);
        mv.visitInsn(Opcodes.FCMPL);
        mv.visitJumpInsn(Opcodes.IFNE, fail);
        if (overflowThreshold != null) {
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitLdcInsn(overflowThreshold);
            mv.visitInsn(Opcodes.FCMPL);
            mv.visitJumpInsn(Opcodes.IFEQ, fail);
        }
        mv.visitVarInsn(Opcodes.FLOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, ownerInternalName, HELPER_PREFIX + "isNegZeroF", "(F)Z", isInterface);
        mv.visitJumpInsn(Opcodes.IFNE, fail);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(fail);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
    }

    private void emitDoubleToIntegralExact(
            MethodVisitor mv, int toIntOrLong, int narrowOpcode, int backToDouble, @Nullable Double overflowThreshold) {
        needsNegZeroDouble = true;
        Label fail = new Label();
        mv.visitVarInsn(Opcodes.DLOAD, 0);
        mv.visitVarInsn(Opcodes.DLOAD, 0);
        mv.visitInsn(toIntOrLong);
        if (narrowOpcode != 0) {
            mv.visitInsn(narrowOpcode);
        }
        mv.visitInsn(backToDouble);
        mv.visitInsn(Opcodes.DCMPL);
        mv.visitJumpInsn(Opcodes.IFNE, fail);
        if (overflowThreshold != null) {
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitLdcInsn(overflowThreshold);
            mv.visitInsn(Opcodes.DCMPL);
            mv.visitJumpInsn(Opcodes.IFEQ, fail);
        }
        mv.visitVarInsn(Opcodes.DLOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, ownerInternalName, HELPER_PREFIX + "isNegZeroD", "(D)Z", isInterface);
        mv.visitJumpInsn(Opcodes.IFNE, fail);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(fail);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
    }

    private static void emitDoubleToFloatExact(MethodVisitor mv) {
        Label pass = new Label();
        mv.visitVarInsn(Opcodes.DLOAD, 0);
        mv.visitVarInsn(Opcodes.DLOAD, 0);
        mv.visitInsn(Opcodes.D2F);
        mv.visitInsn(Opcodes.F2D);
        mv.visitInsn(Opcodes.DCMPL);
        mv.visitJumpInsn(Opcodes.IFEQ, pass);
        // Also exact when Double.isNaN(d)
        mv.visitVarInsn(Opcodes.DLOAD, 0);
        mv.visitVarInsn(Opcodes.DLOAD, 0);
        mv.visitInsn(Opcodes.DCMPL);
        mv.visitJumpInsn(Opcodes.IFNE, pass);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(pass);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
    }

    private void emitNegZeroHelper(boolean isDouble) {
        String name = HELPER_PREFIX + (isDouble ? "isNegZeroD" : "isNegZeroF");
        String desc = isDouble ? "(D)Z" : "(F)Z";
        MethodVisitor mv = cv.visitMethod(helperAccess(), name, desc, null, null);
        if (mv == null) {
            return;
        }
        mv.visitCode();
        Label notNegZero = new Label();
        if (isDouble) {
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "doubleToRawLongBits", "(D)J", false);
            mv.visitLdcInsn(Long.MIN_VALUE);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, notNegZero);
        } else {
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "floatToRawIntBits", "(F)I", false);
            mv.visitLdcInsn(Integer.MIN_VALUE);
            mv.visitJumpInsn(Opcodes.IF_ICMPNE, notNegZero);
        }
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitLabel(notNegZero);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private int helperAccess() {
        // Interfaces in Java 8 forbid private methods; public synthetic is valid in Java 8 interface bytecode.
        int visibility = isInterface ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE;
        return visibility | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC;
    }
}
