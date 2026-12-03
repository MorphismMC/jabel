package net.morphismmc.jabel.feature.pattern;

import java.util.List;
import java.util.function.BiConsumer;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Emits synthetic static Java 8 helper methods ({@code $jabel$typeSwitch$*}, {@code $jabel$enumSwitch$*},
 * and {@code $jabel$intLabelEq}) replacing {@code SwitchBootstraps} {@code invokedynamic} sites.
 */
final class SwitchBootstrapEmitter {

    enum SwitchKind {
        TYPE_SWITCH,
        ENUM_SWITCH
    }

    @SuppressWarnings("ArrayRecordComponent") // bsmArgs array is opaque data; record's default equals is fine here
    record SynthesizedSwitch(SwitchKind kind, String methodName, String descriptor, Object[] labels) {}

    private record EnumConstantRef(String enumInternalName, String constantName) {}

    private final ClassVisitor cv;
    private final String thisClass;
    private final boolean isInterface;
    private final BiConsumer<String, String> exactHelperRequester;
    private boolean needsIntLabelEqHelper;

    SwitchBootstrapEmitter(
            ClassVisitor cv, String thisClass, boolean isInterface, BiConsumer<String, String> exactHelperRequester) {
        this.cv = cv;
        this.thisClass = thisClass;
        this.isInterface = isInterface;
        this.exactHelperRequester = exactHelperRequester;
    }

    void emitAll(List<SynthesizedSwitch> synthesized) {
        for (SynthesizedSwitch sw : synthesized) {
            emitSwitchHelper(sw);
        }
        if (needsIntLabelEqHelper) {
            emitIntLabelEqHelper();
        }
    }

    private void emitSwitchHelper(SynthesizedSwitch sw) {
        MethodVisitor mv = cv.visitMethod(helperAccess(), sw.methodName(), sw.descriptor(), null, null);
        if (mv == null) {
            return;
        }
        mv.visitCode();

        Type selectorType = Type.getArgumentTypes(sw.descriptor())[0];
        boolean primitiveSelector = selectorType.getSort() != Type.OBJECT && selectorType.getSort() != Type.ARRAY;
        int restartSlot = selectorType.getSize();
        Object[] labels = sw.labels();

        if (!primitiveSelector) {
            // if (target == null) return -1;
            Label notNull = new Label();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitJumpInsn(Opcodes.IFNONNULL, notNull);
            mv.visitInsn(Opcodes.ICONST_M1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitLabel(notNull);
        }

        // if (restartIndex < 0 || restartIndex > labels.length) throw new IndexOutOfBoundsException();
        Label boundsOk = new Label();
        Label throwBounds = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, restartSlot);
        mv.visitJumpInsn(Opcodes.IFLT, throwBounds);
        mv.visitVarInsn(Opcodes.ILOAD, restartSlot);
        PrimitiveSwitchSupport.pushInt(mv, labels.length);
        mv.visitJumpInsn(Opcodes.IF_ICMPLE, boundsOk);

        mv.visitLabel(throwBounds);
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/IndexOutOfBoundsException");
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/IndexOutOfBoundsException", "<init>", "()V", false);
        mv.visitInsn(Opcodes.ATHROW);

        mv.visitLabel(boundsOk);
        if (labels.length == 0) {
            emitReturnIndex(mv, 0);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            return;
        }

        Label[] caseLabels = new Label[labels.length];
        for (int i = 0; i < labels.length; i++) {
            caseLabels[i] = new Label();
        }
        Label defaultReturn = new Label();

        mv.visitVarInsn(Opcodes.ILOAD, restartSlot);
        mv.visitTableSwitchInsn(0, labels.length - 1, defaultReturn, caseLabels);

        for (int i = 0; i < labels.length; i++) {
            mv.visitLabel(caseLabels[i]);
            Label nextCase = (i + 1 < labels.length) ? caseLabels[i + 1] : defaultReturn;
            if (primitiveSelector) {
                PrimitiveSwitchSupport.emitPrimitiveSelectorLabelCheck(
                        mv, thisClass, isInterface, exactHelperRequester, selectorType, labels[i], i, nextCase);
            } else {
                emitReferenceSelectorLabelCheck(mv, sw.kind(), selectorType, labels[i], i, nextCase);
            }
        }

        mv.visitLabel(defaultReturn);
        emitReturnIndex(mv, labels.length);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private void emitReferenceSelectorLabelCheck(
            MethodVisitor mv, SwitchKind kind, Type selectorType, Object label, int index, Label nextCase) {
        if (label instanceof Type type) {
            if (type.getSort() != Type.OBJECT && type.getSort() != Type.ARRAY) {
                Type boxedSelectorPrim = PrimitiveSwitchSupport.unboxType(selectorType);
                if (boxedSelectorPrim != null) {
                    PrimitiveSwitchSupport.emitUnboxAndExactMatch(
                            mv,
                            thisClass,
                            isInterface,
                            exactHelperRequester,
                            selectorType,
                            boxedSelectorPrim,
                            type,
                            index,
                            nextCase);
                    return;
                }
                throw new IllegalStateException(
                        "Unsupported primitive type label for selector " + selectorType + ": " + type);
            }
            Type boxedSelectorPrim = PrimitiveSwitchSupport.unboxType(selectorType);
            Type targetPrim = PrimitiveSwitchSupport.unboxType(type);
            if (boxedSelectorPrim != null
                    && targetPrim != null
                    && boxedSelectorPrim.getSort() != targetPrim.getSort()) {
                PrimitiveSwitchSupport.emitUnboxAndExactMatch(
                        mv,
                        thisClass,
                        isInterface,
                        exactHelperRequester,
                        selectorType,
                        boxedSelectorPrim,
                        targetPrim,
                        index,
                        nextCase);
                return;
            }
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, type.getInternalName());
            mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof String str) {
            if (kind == SwitchKind.ENUM_SWITCH) {
                emitEnumNameMatch(mv, "java/lang/Enum", str, nextCase);
            } else {
                mv.visitLdcInsn(str);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
                mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
            }
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof Integer intVal) {
            needsIntLabelEqHelper = true;
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            PrimitiveSwitchSupport.pushInt(mv, intVal);
            mv.visitMethodInsn(
                    Opcodes.INVOKESTATIC, thisClass, "$jabel$intLabelEq", "(Ljava/lang/Object;I)Z", isInterface);
            mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof Long longVal) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Long");
            mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Long");
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Long", "longValue", "()J", false);
            mv.visitLdcInsn(longVal);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof Float floatVal) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Float");
            mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Float");
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Float", "floatValue", "()F", false);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "floatToIntBits", "(F)I", false);
            mv.visitLdcInsn(Float.floatToIntBits(floatVal));
            mv.visitJumpInsn(Opcodes.IF_ICMPNE, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof Double doubleVal) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Double");
            mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Double");
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Double", "doubleValue", "()D", false);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "doubleToLongBits", "(D)J", false);
            mv.visitLdcInsn(Double.doubleToLongBits(doubleVal));
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof ConstantDynamic cd) {
            if ("Ljava/lang/Boolean;".equals(cd.getDescriptor())) {
                boolean expected = "TRUE".equals(cd.getName());
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Boolean");
                mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Boolean");
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z", false);
                mv.visitJumpInsn(expected ? Opcodes.IFEQ : Opcodes.IFNE, nextCase);
                emitReturnIndex(mv, index);
                return;
            }
            if ("Ljava/lang/Class;".equals(cd.getDescriptor())) {
                Type targetPrim = Type.getType(cd.getName());
                Type boxedSelectorPrim = PrimitiveSwitchSupport.unboxType(selectorType);
                if (boxedSelectorPrim != null) {
                    PrimitiveSwitchSupport.emitUnboxAndExactMatch(
                            mv,
                            thisClass,
                            isInterface,
                            exactHelperRequester,
                            selectorType,
                            boxedSelectorPrim,
                            targetPrim,
                            index,
                            nextCase);
                    return;
                }
                String wrapper = PrimitiveSwitchSupport.boxInternalName(targetPrim);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, wrapper);
                mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                emitReturnIndex(mv, index);
                return;
            }
            EnumConstantRef enumRef = extractEnumDesc(cd);
            emitEnumNameMatch(mv, enumRef.enumInternalName(), enumRef.constantName(), nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        throw new IllegalStateException("Unsupported SwitchBootstraps label constant: " + label);
    }

    private static void emitEnumNameMatch(MethodVisitor mv, String enumInternal, String constantName, Label nextCase) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, enumInternal);
        mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
        mv.visitLdcInsn(constantName);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Enum");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Enum", "name", "()Ljava/lang/String;", false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
        mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
    }

    private static void emitReturnIndex(MethodVisitor mv, int index) {
        PrimitiveSwitchSupport.pushInt(mv, index);
        mv.visitInsn(Opcodes.IRETURN);
    }

    private void emitIntLabelEqHelper() {
        MethodVisitor mv = cv.visitMethod(helperAccess(), "$jabel$intLabelEq", "(Ljava/lang/Object;I)Z", null, null);
        if (mv == null) {
            return;
        }
        mv.visitCode();

        Label checkChar = new Label();
        Label checkNumber = new Label();
        Label returnFalse = new Label();
        Label returnTrue = new Label();

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Integer");
        mv.visitJumpInsn(Opcodes.IFNE, checkNumber);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Byte");
        mv.visitJumpInsn(Opcodes.IFNE, checkNumber);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Short");
        mv.visitJumpInsn(Opcodes.IFEQ, checkChar);

        mv.visitLabel(checkNumber);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Number");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Number", "intValue", "()I", false);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitJumpInsn(Opcodes.IF_ICMPEQ, returnTrue);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);

        mv.visitLabel(checkChar);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Character");
        mv.visitJumpInsn(Opcodes.IFEQ, returnFalse);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Character");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Character", "charValue", "()C", false);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitJumpInsn(Opcodes.IF_ICMPEQ, returnTrue);

        mv.visitLabel(returnFalse);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);

        mv.visitLabel(returnTrue);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static EnumConstantRef extractEnumDesc(ConstantDynamic cd) {
        if (!"Ljava/lang/Enum$EnumDesc;".equals(cd.getDescriptor())) {
            throw new IllegalStateException("Unsupported ConstantDynamic label descriptor: " + cd.getDescriptor());
        }
        String classBinaryName = null;
        String constantName = null;
        for (int i = 0; i < cd.getBootstrapMethodArgumentCount(); i++) {
            Object arg = cd.getBootstrapMethodArgument(i);
            if (arg instanceof ConstantDynamic inner
                    && "Ljava/lang/constant/ClassDesc;".equals(inner.getDescriptor())) {
                for (int j = 0; j < inner.getBootstrapMethodArgumentCount(); j++) {
                    if (inner.getBootstrapMethodArgument(j) instanceof String s) {
                        classBinaryName = s;
                        break;
                    }
                }
            } else if (arg instanceof String s) {
                constantName = s;
            }
        }
        if (classBinaryName == null || constantName == null) {
            throw new IllegalStateException("Could not decode EnumDesc ConstantDynamic: " + cd);
        }
        return new EnumConstantRef(classBinaryName.replace('.', '/'), constantName);
    }

    private int helperAccess() {
        // Interfaces in Java 8 forbid private methods; public synthetic is valid in Java 8 interface bytecode.
        int visibility = isInterface ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE;
        return visibility | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC;
    }
}
