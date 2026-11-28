package net.morphismmc.jabel.feature;

import net.morphismmc.jabel.JabelConfig;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LanguageFeature;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Enables Java 25 primitive type patterns (JEP 507) and lowers {@code java/lang/runtime/ExactConversionsSupport}
 * invocations into self-contained static synthetic helper methods compatible with Java 8.
 */
public final class PrimitivePatternFeature implements LanguageFeature {

    private static final String EXACT_CONVERSIONS_SUPPORT = "java/lang/runtime/ExactConversionsSupport";
    private static final String HELPER_PREFIX = "$jabel$exact$";

    private static final Set<String> FEATURES = Set.of("PRIMITIVE_PATTERNS");
    private static final Set<String> PHANTOMS = Set.of(
            "java.lang.runtime.ExactConversionsSupport",
            "java.lang.runtime.SwitchBootstraps",
            "java.lang.MatchException",
            "java.lang.invoke.ConstantBootstraps"
    );

    @Override
    public String id() {
        return "primitive-patterns";
    }

    @Override
    public int introducedIn() {
        return 25;
    }

    @Override
    public int order() {
        return 450;
    }

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }

    @Override
    public Set<String> phantomSymbols() {
        return PHANTOMS;
    }

    @Override
    public boolean needsTransformation(ClassMetadata metadata, JabelConfig config) {
        return metadata.usesExactConversionsSupport() || metadata.usesSwitchBootstrapsIndy();
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        return new ExactConversionsClassVisitor(delegate, metadata.name(), metadata.isInterface());
    }

    private static final class ExactConversionsClassVisitor extends ClassVisitor {

        private final String thisClass;
        private final boolean isInterface;
        private final Map<String, String> requestedHelpers = new LinkedHashMap<>();
        private boolean needsNegZeroFloat;
        private boolean needsNegZeroDouble;

        ExactConversionsClassVisitor(ClassVisitor delegate, String thisClass, boolean isInterface) {
            super(Opcodes.ASM9, delegate);
            this.thisClass = thisClass;
            this.isInterface = isInterface;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            if (mv == null) {
                return null;
            }
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean ownerIsInterface) {
                    if (opcode == Opcodes.INVOKESTATIC && EXACT_CONVERSIONS_SUPPORT.equals(owner)) {
                        requestedHelpers.putIfAbsent(mName, mDesc);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, HELPER_PREFIX + mName, mDesc, isInterface);
                        return;
                    }
                    super.visitMethodInsn(opcode, owner, mName, mDesc, ownerIsInterface);
                }
            };
        }

        @Override
        public void visitEnd() {
            for (Map.Entry<String, String> entry : requestedHelpers.entrySet()) {
                emitExactConversionHelper(entry.getKey(), entry.getValue());
            }
            if (needsNegZeroFloat) {
                emitNegZeroFloatHelper();
            }
            if (needsNegZeroDouble) {
                emitNegZeroDoubleHelper();
            }
            super.visitEnd();
        }

        private int helperAccess() {
            int visibility = isInterface ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE;
            return visibility | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC;
        }

        private void emitExactConversionHelper(String methodName, String descriptor) {
            MethodVisitor mv = super.visitMethod(helperAccess(), HELPER_PREFIX + methodName, descriptor, null, null);
            mv.visitCode();

            switch (methodName) {
                case "isIntToByteExact" -> emitIntNarrowExact(mv, Opcodes.I2B);
                case "isIntToShortExact" -> emitIntNarrowExact(mv, Opcodes.I2S);
                case "isIntToCharExact" -> emitIntNarrowExact(mv, Opcodes.I2C);
                case "isIntToFloatExact" -> emitIntToFloatExact(mv);
                case "isLongToByteExact" -> emitLongSubIntExact(mv, Opcodes.I2B);
                case "isLongToShortExact" -> emitLongSubIntExact(mv, Opcodes.I2S);
                case "isLongToCharExact" -> emitLongSubIntExact(mv, Opcodes.I2C);
                case "isLongToIntExact" -> emitLongToIntExact(mv);
                case "isLongToFloatExact" -> emitLongToFpExact(mv, Opcodes.L2F, Opcodes.F2L);
                case "isLongToDoubleExact" -> emitLongToFpExact(mv, Opcodes.L2D, Opcodes.D2L);
                case "isFloatToByteExact" -> emitFloatToSubIntExact(mv, Opcodes.I2B);
                case "isFloatToShortExact" -> emitFloatToSubIntExact(mv, Opcodes.I2S);
                case "isFloatToCharExact" -> emitFloatToSubIntExact(mv, Opcodes.I2C);
                case "isFloatToIntExact" -> emitFloatToIntExact(mv);
                case "isFloatToLongExact" -> emitFloatToLongExact(mv);
                case "isDoubleToByteExact" -> emitDoubleToSubIntExact(mv, Opcodes.I2B);
                case "isDoubleToShortExact" -> emitDoubleToSubIntExact(mv, Opcodes.I2S);
                case "isDoubleToCharExact" -> emitDoubleToSubIntExact(mv, Opcodes.I2C);
                case "isDoubleToIntExact" -> emitDoubleToIntExact(mv);
                case "isDoubleToLongExact" -> emitDoubleToLongExact(mv);
                case "isDoubleToFloatExact" -> emitDoubleToFloatExact(mv);
                default -> throw new IllegalStateException("Unsupported ExactConversionsSupport method: " + methodName);
            }

            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static void emitIntNarrowExact(MethodVisitor mv, int narrowOpcode) {
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.ILOAD, 0);
            mv.visitVarInsn(Opcodes.ILOAD, 0);
            mv.visitInsn(narrowOpcode);
            mv.visitJumpInsn(Opcodes.IF_ICMPNE, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private static void emitIntToFloatExact(MethodVisitor mv) {
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.ILOAD, 0);
            mv.visitVarInsn(Opcodes.ILOAD, 0);
            mv.visitInsn(Opcodes.I2F);
            mv.visitInsn(Opcodes.F2I);
            mv.visitJumpInsn(Opcodes.IF_ICMPNE, fail);
            mv.visitVarInsn(Opcodes.ILOAD, 0);
            mv.visitLdcInsn(Integer.MAX_VALUE);
            mv.visitJumpInsn(Opcodes.IF_ICMPEQ, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private static void emitLongSubIntExact(MethodVisitor mv, int narrowOpcode) {
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitInsn(Opcodes.L2I);
            mv.visitInsn(narrowOpcode);
            mv.visitInsn(Opcodes.I2L);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private static void emitLongToIntExact(MethodVisitor mv) {
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitInsn(Opcodes.L2I);
            mv.visitInsn(Opcodes.I2L);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private static void emitLongToFpExact(MethodVisitor mv, int toFpOpcode, int toLongOpcode) {
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitInsn(toFpOpcode);
            mv.visitInsn(toLongOpcode);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitLdcInsn(Long.MAX_VALUE);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFEQ, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private void emitFloatToSubIntExact(MethodVisitor mv, int narrowOpcode) {
            needsNegZeroFloat = true;
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitInsn(Opcodes.F2I);
            mv.visitInsn(narrowOpcode);
            mv.visitInsn(Opcodes.I2F);
            mv.visitInsn(Opcodes.FCMPL);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, HELPER_PREFIX + "isNegZeroF", "(F)Z", isInterface);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private void emitFloatToIntExact(MethodVisitor mv) {
            needsNegZeroFloat = true;
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitInsn(Opcodes.F2I);
            mv.visitInsn(Opcodes.I2F);
            mv.visitInsn(Opcodes.FCMPL);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitLdcInsn(0x1.0p31f);
            mv.visitInsn(Opcodes.FCMPL);
            mv.visitJumpInsn(Opcodes.IFEQ, fail);
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, HELPER_PREFIX + "isNegZeroF", "(F)Z", isInterface);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private void emitFloatToLongExact(MethodVisitor mv) {
            needsNegZeroFloat = true;
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitInsn(Opcodes.F2L);
            mv.visitInsn(Opcodes.L2F);
            mv.visitInsn(Opcodes.FCMPL);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitLdcInsn(0x1.0p63f);
            mv.visitInsn(Opcodes.FCMPL);
            mv.visitJumpInsn(Opcodes.IFEQ, fail);
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, HELPER_PREFIX + "isNegZeroF", "(F)Z", isInterface);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private void emitDoubleToSubIntExact(MethodVisitor mv, int narrowOpcode) {
            needsNegZeroDouble = true;
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitInsn(Opcodes.D2I);
            mv.visitInsn(narrowOpcode);
            mv.visitInsn(Opcodes.I2D);
            mv.visitInsn(Opcodes.DCMPL);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, HELPER_PREFIX + "isNegZeroD", "(D)Z", isInterface);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private void emitDoubleToIntExact(MethodVisitor mv) {
            needsNegZeroDouble = true;
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitInsn(Opcodes.D2I);
            mv.visitInsn(Opcodes.I2D);
            mv.visitInsn(Opcodes.DCMPL);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, HELPER_PREFIX + "isNegZeroD", "(D)Z", isInterface);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(fail);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private void emitDoubleToLongExact(MethodVisitor mv) {
            needsNegZeroDouble = true;
            Label fail = new Label();
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitInsn(Opcodes.D2L);
            mv.visitInsn(Opcodes.L2D);
            mv.visitInsn(Opcodes.DCMPL);
            mv.visitJumpInsn(Opcodes.IFNE, fail);
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitLdcInsn(0x1.0p63d);
            mv.visitInsn(Opcodes.DCMPL);
            mv.visitJumpInsn(Opcodes.IFEQ, fail);
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, HELPER_PREFIX + "isNegZeroD", "(D)Z", isInterface);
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

        private void emitNegZeroFloatHelper() {
            MethodVisitor mv = super.visitMethod(helperAccess(), HELPER_PREFIX + "isNegZeroF", "(F)Z", null, null);
            mv.visitCode();
            Label notNegZero = new Label();
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "floatToRawIntBits", "(F)I", false);
            mv.visitLdcInsn(Integer.MIN_VALUE);
            mv.visitJumpInsn(Opcodes.IF_ICMPNE, notNegZero);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(notNegZero);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private void emitNegZeroDoubleHelper() {
            MethodVisitor mv = super.visitMethod(helperAccess(), HELPER_PREFIX + "isNegZeroD", "(D)Z", null, null);
            mv.visitCode();
            Label notNegZero = new Label();
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "doubleToRawLongBits", "(D)J", false);
            mv.visitLdcInsn(Long.MIN_VALUE);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, notNegZero);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(notNegZero);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }
}
