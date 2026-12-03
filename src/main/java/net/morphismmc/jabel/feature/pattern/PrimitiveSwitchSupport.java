package net.morphismmc.jabel.feature.pattern;

import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Emits primitive-selector label dispatch and boxed/unboxed exactness checks
 * (recording required exact-conversion helpers for {@link ExactConversionEmitter})
 * for {@link SwitchBootstrapEmitter}.
 */
final class PrimitiveSwitchSupport {

    private enum PrimitiveInfo {
        BOOLEAN(Type.BOOLEAN, "Z", "java/lang/Boolean", "booleanValue", "Boolean"),
        BYTE(Type.BYTE, "B", "java/lang/Byte", "byteValue", "Byte"),
        SHORT(Type.SHORT, "S", "java/lang/Short", "shortValue", "Short"),
        CHAR(Type.CHAR, "C", "java/lang/Character", "charValue", "Char"),
        INT(Type.INT, "I", "java/lang/Integer", "intValue", "Int"),
        LONG(Type.LONG, "J", "java/lang/Long", "longValue", "Long"),
        FLOAT(Type.FLOAT, "F", "java/lang/Float", "floatValue", "Float"),
        DOUBLE(Type.DOUBLE, "D", "java/lang/Double", "doubleValue", "Double");

        final int sort;
        final String descriptor;
        final String wrapperInternal;
        final String unboxMethod;
        final String exactName;

        PrimitiveInfo(int sort, String descriptor, String wrapperInternal, String unboxMethod, String exactName) {
            this.sort = sort;
            this.descriptor = descriptor;
            this.wrapperInternal = wrapperInternal;
            this.unboxMethod = unboxMethod;
            this.exactName = exactName;
        }

        Type asmType() {
            return Type.getType(descriptor);
        }

        static @Nullable PrimitiveInfo byWrapper(String internalName) {
            for (PrimitiveInfo info : values()) {
                if (info.wrapperInternal.equals(internalName)) {
                    return info;
                }
            }
            return null;
        }

        static PrimitiveInfo bySort(int sort) {
            for (PrimitiveInfo info : values()) {
                if (info.sort == sort) {
                    return info;
                }
            }
            throw new IllegalStateException("Not a primitive sort: " + sort);
        }
    }

    private PrimitiveSwitchSupport() {}

    static void emitPrimitiveSelectorLabelCheck(
            MethodVisitor mv,
            String thisClass,
            boolean isInterface,
            BiConsumer<String, String> exactHelperRequester,
            Type selectorType,
            Object label,
            int index,
            Label nextCase) {
        if (label instanceof ConstantDynamic cd) {
            if ("Ljava/lang/Boolean;".equals(cd.getDescriptor())) {
                if (selectorType.getSort() != Type.BOOLEAN) {
                    mv.visitJumpInsn(Opcodes.GOTO, nextCase);
                    return;
                }
                boolean expected = "TRUE".equals(cd.getName());
                mv.visitVarInsn(Opcodes.ILOAD, 0);
                mv.visitJumpInsn(expected ? Opcodes.IFEQ : Opcodes.IFNE, nextCase);
                emitReturnIndex(mv, index);
                return;
            }
            if ("Ljava/lang/Class;".equals(cd.getDescriptor())) {
                Type targetPrim = Type.getType(cd.getName());
                emitPrimitiveExactMatch(
                        mv, thisClass, isInterface, exactHelperRequester, selectorType, targetPrim, index, nextCase);
                return;
            }
            mv.visitJumpInsn(Opcodes.GOTO, nextCase);
            return;
        }

        if (label instanceof Integer intVal) {
            switch (selectorType.getSort()) {
                case Type.BYTE, Type.SHORT, Type.CHAR, Type.INT -> {
                    mv.visitVarInsn(Opcodes.ILOAD, 0);
                    pushInt(mv, intVal);
                    mv.visitJumpInsn(Opcodes.IF_ICMPNE, nextCase);
                    emitReturnIndex(mv, index);
                }
                default -> mv.visitJumpInsn(Opcodes.GOTO, nextCase);
            }
            return;
        }

        if (label instanceof Long longVal) {
            if (selectorType.getSort() != Type.LONG) {
                mv.visitJumpInsn(Opcodes.GOTO, nextCase);
                return;
            }
            mv.visitVarInsn(Opcodes.LLOAD, 0);
            mv.visitLdcInsn(longVal);
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof Float floatVal) {
            if (selectorType.getSort() != Type.FLOAT) {
                mv.visitJumpInsn(Opcodes.GOTO, nextCase);
                return;
            }
            mv.visitVarInsn(Opcodes.FLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "floatToIntBits", "(F)I", false);
            mv.visitLdcInsn(Float.floatToIntBits(floatVal));
            mv.visitJumpInsn(Opcodes.IF_ICMPNE, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof Double doubleVal) {
            if (selectorType.getSort() != Type.DOUBLE) {
                mv.visitJumpInsn(Opcodes.GOTO, nextCase);
                return;
            }
            mv.visitVarInsn(Opcodes.DLOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "doubleToLongBits", "(D)J", false);
            mv.visitLdcInsn(Double.doubleToLongBits(doubleVal));
            mv.visitInsn(Opcodes.LCMP);
            mv.visitJumpInsn(Opcodes.IFNE, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        if (label instanceof Type type) {
            Type targetPrim = unboxType(type);
            if (targetPrim != null) {
                emitPrimitiveExactMatch(
                        mv, thisClass, isInterface, exactHelperRequester, selectorType, targetPrim, index, nextCase);
                return;
            }
            if (isPrimitiveCompatibleReference(selectorType, type.getInternalName())) {
                emitReturnIndex(mv, index);
            } else {
                mv.visitJumpInsn(Opcodes.GOTO, nextCase);
            }
            return;
        }

        mv.visitJumpInsn(Opcodes.GOTO, nextCase);
    }

    static void emitUnboxAndExactMatch(
            MethodVisitor mv,
            String thisClass,
            boolean isInterface,
            BiConsumer<String, String> exactHelperRequester,
            Type boxedSelectorType,
            Type selectorPrim,
            Type targetPrim,
            int index,
            Label nextCase) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        emitUnbox(mv, boxedSelectorType.getInternalName(), selectorPrim);
        emitExactCheckOnStack(
                mv, thisClass, isInterface, exactHelperRequester, selectorPrim, targetPrim, index, nextCase);
    }

    static @Nullable Type unboxType(Type type) {
        if (type.getSort() != Type.OBJECT) {
            return null;
        }
        PrimitiveInfo info = PrimitiveInfo.byWrapper(type.getInternalName());
        return info == null ? null : info.asmType();
    }

    static String boxInternalName(Type prim) {
        return PrimitiveInfo.bySort(prim.getSort()).wrapperInternal;
    }

    private static void emitPrimitiveExactMatch(
            MethodVisitor mv,
            String thisClass,
            boolean isInterface,
            BiConsumer<String, String> exactHelperRequester,
            Type selectorPrim,
            Type targetPrim,
            int index,
            Label nextCase) {
        int from = selectorPrim.getSort();
        int to = targetPrim.getSort();
        if (isUnconditionalExact(from, to)) {
            emitReturnIndex(mv, index);
            return;
        }
        if (from == Type.BOOLEAN || to == Type.BOOLEAN) {
            mv.visitJumpInsn(Opcodes.GOTO, nextCase);
            return;
        }
        mv.visitVarInsn(selectorPrim.getOpcode(Opcodes.ILOAD), 0);
        emitExactCheckOnStack(
                mv, thisClass, isInterface, exactHelperRequester, selectorPrim, targetPrim, index, nextCase);
    }

    private static void emitExactCheckOnStack(
            MethodVisitor mv,
            String thisClass,
            boolean isInterface,
            BiConsumer<String, String> exactHelperRequester,
            Type selectorPrim,
            Type targetPrim,
            int index,
            Label nextCase) {
        int from = selectorPrim.getSort();
        int to = targetPrim.getSort();
        if (isUnconditionalExact(from, to)) {
            mv.visitInsn(selectorPrim.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
            emitReturnIndex(mv, index);
            return;
        }
        if (from == Type.BOOLEAN || to == Type.BOOLEAN) {
            mv.visitInsn(selectorPrim.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
            mv.visitJumpInsn(Opcodes.GOTO, nextCase);
            return;
        }

        if ((from == Type.BYTE || from == Type.SHORT) && to == Type.CHAR) {
            mv.visitJumpInsn(Opcodes.IFLT, nextCase);
            emitReturnIndex(mv, index);
            return;
        }

        String methodName = exactConversionMethodName(from, to);
        String paramDesc =
                (from == Type.BYTE || from == Type.SHORT || from == Type.CHAR) ? "I" : selectorPrim.getDescriptor();
        String desc = "(" + paramDesc + ")Z";
        exactHelperRequester.accept(methodName, desc);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC, thisClass, ExactConversionEmitter.HELPER_PREFIX + methodName, desc, isInterface);
        mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
        emitReturnIndex(mv, index);
    }

    private static boolean isUnconditionalExact(int from, int to) {
        if (from == to) {
            return true;
        }
        return switch (from) {
            case Type.BYTE ->
                to == Type.SHORT || to == Type.INT || to == Type.LONG || to == Type.FLOAT || to == Type.DOUBLE;
            case Type.SHORT, Type.CHAR -> to == Type.INT || to == Type.LONG || to == Type.FLOAT || to == Type.DOUBLE;
            case Type.INT -> to == Type.LONG || to == Type.DOUBLE;
            case Type.FLOAT -> to == Type.DOUBLE;
            default -> false;
        };
    }

    private static String exactConversionMethodName(int from, int to) {
        String fromName = (from == Type.BYTE || from == Type.SHORT || from == Type.CHAR)
                ? "Int"
                : PrimitiveInfo.bySort(from).exactName;
        String toName = PrimitiveInfo.bySort(to).exactName;
        return "is" + fromName + "To" + toName + "Exact";
    }

    private static void emitUnbox(MethodVisitor mv, String wrapperInternal, Type prim) {
        PrimitiveInfo info = PrimitiveInfo.bySort(prim.getSort());
        mv.visitTypeInsn(Opcodes.CHECKCAST, wrapperInternal);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, wrapperInternal, info.unboxMethod, "()" + prim.getDescriptor(), false);
    }

    private static boolean isPrimitiveCompatibleReference(Type selectorPrim, String refInternalName) {
        return switch (refInternalName) {
            case "java/lang/Object", "java/lang/Comparable", "java/io/Serializable", "java/lang/constant/Constable" ->
                true;
            case "java/lang/Number" -> selectorPrim.getSort() != Type.BOOLEAN && selectorPrim.getSort() != Type.CHAR;
            case "java/lang/constant/ConstantDesc" ->
                selectorPrim.getSort() == Type.INT
                        || selectorPrim.getSort() == Type.LONG
                        || selectorPrim.getSort() == Type.FLOAT
                        || selectorPrim.getSort() == Type.DOUBLE;
            default -> false;
        };
    }

    static void pushInt(MethodVisitor mv, int value) {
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

    private static void emitReturnIndex(MethodVisitor mv, int index) {
        pushInt(mv, index);
        mv.visitInsn(Opcodes.IRETURN);
    }
}
