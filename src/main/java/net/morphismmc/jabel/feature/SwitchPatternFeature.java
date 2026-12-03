package net.morphismmc.jabel.feature;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.morphismmc.jabel.JabelConfig;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LanguageFeature;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Lowers Java 21 pattern matching {@code switch}, record patterns, and Java 25 primitive {@code switch} labels:
 * <ul>
 *   <li>Expands {@code SwitchBootstraps.typeSwitch} and {@code SwitchBootstraps.enumSwitch} {@code invokedynamic}
 *       into synthetic static methods inside the enclosing class (supporting both reference and primitive selectors)</li>
 *   <li>Rewrites {@code java/lang/MatchException} references to {@code java/lang/IllegalStateException}</li>
 * </ul>
 */
final class SwitchPatternFeature implements LanguageFeature {

    private static final String SWITCH_BOOTSTRAPS = "java/lang/runtime/SwitchBootstraps";
    private static final String EXACT_CONVERSIONS = "java/lang/runtime/ExactConversionsSupport";
    private static final String MATCH_EXCEPTION = "java/lang/MatchException";
    private static final String ILLEGAL_STATE_EXCEPTION = "java/lang/IllegalStateException";

    private static final Set<String> FEATURES = Set.of("CASE_NULL", "PATTERN_SWITCH", "RECORD_PATTERNS");

    private static final Set<String> PHANTOMS = Set.of(
            "java.lang.runtime.SwitchBootstraps",
            "java.lang.MatchException",
            "java.lang.Enum$EnumDesc",
            "java.lang.constant.ClassDesc",
            "java.lang.constant.ConstantDesc",
            "java.lang.constant.DynamicConstantDesc",
            "java.lang.constant.DirectMethodHandleDesc",
            "java.lang.constant.DirectMethodHandleDesc$Kind",
            "java.lang.constant.MethodHandleDesc",
            "java.lang.constant.MethodTypeDesc",
            "java.lang.invoke.ConstantBootstraps",
            "java.lang.invoke.TypeDescriptor",
            "java.lang.invoke.TypeDescriptor$OfField",
            "java.lang.invoke.TypeDescriptor$OfMethod");

    private static final Set<String> PHANTOM_INNER_CLASSES = Set.of(
            "java/lang/Enum$EnumDesc",
            "java/lang/constant/DirectMethodHandleDesc$Kind",
            "java/lang/invoke/TypeDescriptor$OfField",
            "java/lang/invoke/TypeDescriptor$OfMethod");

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
        return metadata.usesSwitchBootstrapsIndy() || metadata.referencesMatchException();
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        return new SwitchPatternClassVisitor(delegate, metadata.name(), metadata.isInterface());
    }

    private static final class SwitchPatternClassVisitor extends ClassVisitor {

        private enum SwitchKind {
            TYPE_SWITCH,
            ENUM_SWITCH
        }

        @SuppressWarnings("ArrayRecordComponent") // bsmArgs array is opaque data; record's default equals is fine here
        private record SynthesizedSwitch(SwitchKind kind, String methodName, String descriptor, Object[] labels) {}

        private final String thisClass;
        private final boolean isInterface;
        private final List<SynthesizedSwitch> synthesized = new ArrayList<>();
        private boolean needsIntLabelEqHelper;
        private int counter;

        SwitchPatternClassVisitor(ClassVisitor delegate, String thisClass, boolean isInterface) {
            super(Opcodes.ASM9, delegate);
            this.thisClass = thisClass;
            this.isInterface = isInterface;
        }

        @Override
        public void visitInnerClass(String name, String outerName, String innerName, int access) {
            if (PHANTOM_INNER_CLASSES.contains(name)) {
                return;
            }
            super.visitInnerClass(name, outerName, innerName, access);
        }

        @Override
        public @Nullable MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String @Nullable [] exceptions) {
            String[] rewrittenExceptions = null;
            if (exceptions != null) {
                rewrittenExceptions = new String[exceptions.length];
                for (int i = 0; i < exceptions.length; i++) {
                    rewrittenExceptions[i] = rewriteInternalName(exceptions[i]);
                }
            }
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, rewrittenExceptions);
            if (mv == null) {
                return null;
            }
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitTypeInsn(int opcode, String type) {
                    super.visitTypeInsn(opcode, rewriteInternalName(type));
                }

                @Override
                public void visitMethodInsn(
                        int opcode, String owner, String mName, String mDesc, boolean ownerIsInterface) {
                    super.visitMethodInsn(
                            opcode, rewriteInternalName(owner), mName, rewriteDescriptor(mDesc), ownerIsInterface);
                }

                @Override
                public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                    super.visitTryCatchBlock(start, end, handler, rewriteInternalName(type));
                }

                @Override
                public void visitLocalVariable(
                        String varName, String varDesc, String varSig, Label start, Label end, int index) {
                    super.visitLocalVariable(varName, rewriteDescriptor(varDesc), varSig, start, end, index);
                }

                @Override
                public void visitLdcInsn(Object value) {
                    if (value instanceof Type t && MATCH_EXCEPTION.equals(t.getInternalName())) {
                        super.visitLdcInsn(Type.getObjectType(ILLEGAL_STATE_EXCEPTION));
                    } else {
                        super.visitLdcInsn(value);
                    }
                }

                @Override
                public void visitInvokeDynamicInsn(String indyName, String indyDesc, Handle bsm, Object... bsmArgs) {
                    if (SWITCH_BOOTSTRAPS.equals(bsm.getOwner())) {
                        SwitchKind kind = switch (bsm.getName()) {
                            case "typeSwitch" -> SwitchKind.TYPE_SWITCH;
                            case "enumSwitch" -> SwitchKind.ENUM_SWITCH;
                            default ->
                                throw new IllegalStateException(
                                        "Unsupported SwitchBootstraps method: " + bsm.getName());
                        };
                        String helperName = "$jabel$" + bsm.getName() + "$" + counter++;
                        synthesized.add(new SynthesizedSwitch(kind, helperName, indyDesc, bsmArgs));
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, helperName, indyDesc, isInterface);
                        return;
                    }
                    super.visitInvokeDynamicInsn(indyName, indyDesc, bsm, bsmArgs);
                }
            };
        }

        @Override
        public void visitEnd() {
            for (SynthesizedSwitch sw : synthesized) {
                emitSwitchHelper(sw);
            }
            if (needsIntLabelEqHelper) {
                emitIntLabelEqHelper();
            }
            super.visitEnd();
        }

        private int helperAccess() {
            // Interfaces in Java 8 forbid private methods; public synthetic is valid in Java 8 interface bytecode.
            int visibility = isInterface ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE;
            return visibility | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC;
        }

        private void emitSwitchHelper(SynthesizedSwitch sw) {
            MethodVisitor mv = super.visitMethod(helperAccess(), sw.methodName(), sw.descriptor(), null, null);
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
            pushInt(mv, labels.length);
            mv.visitJumpInsn(Opcodes.IF_ICMPLE, boundsOk);

            mv.visitLabel(throwBounds);
            mv.visitTypeInsn(Opcodes.NEW, "java/lang/IndexOutOfBoundsException");
            mv.visitInsn(Opcodes.DUP);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/IndexOutOfBoundsException", "<init>", "()V", false);
            mv.visitInsn(Opcodes.ATHROW);

            mv.visitLabel(boundsOk);
            if (labels.length == 0) {
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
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
                    emitPrimitiveSelectorLabelCheck(mv, selectorType, labels[i], i, nextCase);
                } else {
                    emitReferenceSelectorLabelCheck(mv, sw.kind(), selectorType, labels[i], i, nextCase);
                }
            }

            mv.visitLabel(defaultReturn);
            pushInt(mv, labels.length);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private void emitPrimitiveSelectorLabelCheck(
                MethodVisitor mv, Type selectorType, Object label, int index, Label nextCase) {
            if (label instanceof ConstantDynamic cd) {
                if ("Ljava/lang/Boolean;".equals(cd.getDescriptor())) {
                    if (selectorType.getSort() != Type.BOOLEAN) {
                        mv.visitJumpInsn(Opcodes.GOTO, nextCase);
                        return;
                    }
                    boolean expected = "TRUE".equals(cd.getName());
                    mv.visitVarInsn(Opcodes.ILOAD, 0);
                    mv.visitJumpInsn(expected ? Opcodes.IFEQ : Opcodes.IFNE, nextCase);
                    pushInt(mv, index);
                    mv.visitInsn(Opcodes.IRETURN);
                    return;
                }
                if ("Ljava/lang/Class;".equals(cd.getDescriptor())) {
                    Type targetPrim = Type.getType(cd.getName());
                    emitPrimitiveExactMatch(mv, selectorType, targetPrim, index, nextCase);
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
                        pushInt(mv, index);
                        mv.visitInsn(Opcodes.IRETURN);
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
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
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
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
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
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
                return;
            }

            if (label instanceof Type type) {
                Type targetPrim = unboxType(type);
                if (targetPrim != null) {
                    emitPrimitiveExactMatch(mv, selectorType, targetPrim, index, nextCase);
                    return;
                }
                if (isPrimitiveCompatibleReference(selectorType, type.getInternalName())) {
                    pushInt(mv, index);
                    mv.visitInsn(Opcodes.IRETURN);
                } else {
                    mv.visitJumpInsn(Opcodes.GOTO, nextCase);
                }
                return;
            }

            mv.visitJumpInsn(Opcodes.GOTO, nextCase);
        }

        private void emitReferenceSelectorLabelCheck(
                MethodVisitor mv, SwitchKind kind, Type selectorType, Object label, int index, Label nextCase) {
            if (label instanceof Type type) {
                if (type.getSort() != Type.OBJECT && type.getSort() != Type.ARRAY) {
                    Type boxedSelectorPrim = unboxType(selectorType);
                    if (boxedSelectorPrim != null) {
                        emitUnboxAndExactMatch(mv, selectorType, boxedSelectorPrim, type, index, nextCase);
                        return;
                    }
                    throw new IllegalStateException(
                            "Unsupported primitive type label for selector " + selectorType + ": " + type);
                }
                Type boxedSelectorPrim = unboxType(selectorType);
                Type targetPrim = unboxType(type);
                if (boxedSelectorPrim != null
                        && targetPrim != null
                        && boxedSelectorPrim.getSort() != targetPrim.getSort()) {
                    emitUnboxAndExactMatch(mv, selectorType, boxedSelectorPrim, targetPrim, index, nextCase);
                    return;
                }
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, type.getInternalName());
                mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
                return;
            }

            if (label instanceof String str) {
                if (kind == SwitchKind.ENUM_SWITCH) {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Enum");
                    mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                    mv.visitLdcInsn(str);
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Enum");
                    mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Enum", "name", "()Ljava/lang/String;", false);
                    mv.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
                    mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                } else {
                    mv.visitLdcInsn(str);
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
                    mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                }
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
                return;
            }

            if (label instanceof Integer intVal) {
                needsIntLabelEqHelper = true;
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                pushInt(mv, intVal);
                mv.visitMethodInsn(
                        Opcodes.INVOKESTATIC, thisClass, "$jabel$intLabelEq", "(Ljava/lang/Object;I)Z", isInterface);
                mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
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
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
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
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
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
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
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
                    pushInt(mv, index);
                    mv.visitInsn(Opcodes.IRETURN);
                    return;
                }
                if ("Ljava/lang/Class;".equals(cd.getDescriptor())) {
                    Type targetPrim = Type.getType(cd.getName());
                    Type boxedSelectorPrim = unboxType(selectorType);
                    if (boxedSelectorPrim != null) {
                        emitUnboxAndExactMatch(mv, selectorType, boxedSelectorPrim, targetPrim, index, nextCase);
                        return;
                    }
                    String wrapper = boxInternalName(targetPrim);
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitTypeInsn(Opcodes.INSTANCEOF, wrapper);
                    mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                    pushInt(mv, index);
                    mv.visitInsn(Opcodes.IRETURN);
                    return;
                }
                EnumConstantRef enumRef = extractEnumDesc(cd);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, enumRef.enumInternalName());
                mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                mv.visitLdcInsn(enumRef.constantName());
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Enum");
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Enum", "name", "()Ljava/lang/String;", false);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals", "(Ljava/lang/Object;)Z", false);
                mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
                return;
            }

            throw new IllegalStateException("Unsupported SwitchBootstraps label constant: " + label);
        }

        private static void emitUnboxAndExactMatch(
                MethodVisitor mv,
                Type boxedSelectorType,
                Type selectorPrim,
                Type targetPrim,
                int index,
                Label nextCase) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            emitUnbox(mv, boxedSelectorType.getInternalName(), selectorPrim);
            emitExactCheckOnStack(mv, selectorPrim, targetPrim, index, nextCase);
        }

        private static void emitPrimitiveExactMatch(
                MethodVisitor mv, Type selectorPrim, Type targetPrim, int index, Label nextCase) {
            int from = selectorPrim.getSort();
            int to = targetPrim.getSort();
            if (isUnconditionalExact(from, to)) {
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
                return;
            }
            if (from == Type.BOOLEAN || to == Type.BOOLEAN) {
                mv.visitJumpInsn(Opcodes.GOTO, nextCase);
                return;
            }
            mv.visitVarInsn(selectorPrim.getOpcode(Opcodes.ILOAD), 0);
            emitExactCheckOnStack(mv, selectorPrim, targetPrim, index, nextCase);
        }

        private static void emitExactCheckOnStack(
                MethodVisitor mv, Type selectorPrim, Type targetPrim, int index, Label nextCase) {
            int from = selectorPrim.getSort();
            int to = targetPrim.getSort();
            if (isUnconditionalExact(from, to)) {
                mv.visitInsn(selectorPrim.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
                return;
            }
            if (from == Type.BOOLEAN || to == Type.BOOLEAN) {
                mv.visitInsn(selectorPrim.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
                mv.visitJumpInsn(Opcodes.GOTO, nextCase);
                return;
            }

            if ((from == Type.BYTE || from == Type.SHORT) && to == Type.CHAR) {
                mv.visitJumpInsn(Opcodes.IFLT, nextCase);
                pushInt(mv, index);
                mv.visitInsn(Opcodes.IRETURN);
                return;
            }

            String methodName = exactConversionMethodName(from, to);
            String paramDesc =
                    (from == Type.BYTE || from == Type.SHORT || from == Type.CHAR) ? "I" : selectorPrim.getDescriptor();
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, EXACT_CONVERSIONS, methodName, "(" + paramDesc + ")Z", false);
            mv.visitJumpInsn(Opcodes.IFEQ, nextCase);
            pushInt(mv, index);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private static boolean isUnconditionalExact(int from, int to) {
            if (from == to) {
                return true;
            }
            return switch (from) {
                case Type.BYTE ->
                    to == Type.SHORT || to == Type.INT || to == Type.LONG || to == Type.FLOAT || to == Type.DOUBLE;
                case Type.SHORT, Type.CHAR ->
                    to == Type.INT || to == Type.LONG || to == Type.FLOAT || to == Type.DOUBLE;
                case Type.INT -> to == Type.LONG || to == Type.DOUBLE;
                case Type.FLOAT -> to == Type.DOUBLE;
                default -> false;
            };
        }

        private static String exactConversionMethodName(int from, int to) {
            String fromName = switch (from) {
                case Type.BYTE, Type.SHORT, Type.CHAR, Type.INT -> "Int";
                case Type.LONG -> "Long";
                case Type.FLOAT -> "Float";
                case Type.DOUBLE -> "Double";
                default -> throw new IllegalStateException("Unsupported primitive source sort: " + from);
            };
            String toName = switch (to) {
                case Type.BYTE -> "Byte";
                case Type.SHORT -> "Short";
                case Type.CHAR -> "Char";
                case Type.INT -> "Int";
                case Type.LONG -> "Long";
                case Type.FLOAT -> "Float";
                case Type.DOUBLE -> "Double";
                default -> throw new IllegalStateException("Unsupported primitive target sort: " + to);
            };
            return "is" + fromName + "To" + toName + "Exact";
        }

        private static void emitUnbox(MethodVisitor mv, String wrapperInternal, Type prim) {
            String methodName = switch (prim.getSort()) {
                case Type.BOOLEAN -> "booleanValue";
                case Type.BYTE -> "byteValue";
                case Type.SHORT -> "shortValue";
                case Type.CHAR -> "charValue";
                case Type.INT -> "intValue";
                case Type.LONG -> "longValue";
                case Type.FLOAT -> "floatValue";
                case Type.DOUBLE -> "doubleValue";
                default -> throw new IllegalStateException("Not a primitive: " + prim);
            };
            mv.visitTypeInsn(Opcodes.CHECKCAST, wrapperInternal);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, wrapperInternal, methodName, "()" + prim.getDescriptor(), false);
        }

        private static @Nullable Type unboxType(Type type) {
            if (type.getSort() != Type.OBJECT) {
                return null;
            }
            return switch (type.getInternalName()) {
                case "java/lang/Boolean" -> Type.BOOLEAN_TYPE;
                case "java/lang/Byte" -> Type.BYTE_TYPE;
                case "java/lang/Short" -> Type.SHORT_TYPE;
                case "java/lang/Character" -> Type.CHAR_TYPE;
                case "java/lang/Integer" -> Type.INT_TYPE;
                case "java/lang/Long" -> Type.LONG_TYPE;
                case "java/lang/Float" -> Type.FLOAT_TYPE;
                case "java/lang/Double" -> Type.DOUBLE_TYPE;
                default -> null;
            };
        }

        private static String boxInternalName(Type prim) {
            return switch (prim.getSort()) {
                case Type.BOOLEAN -> "java/lang/Boolean";
                case Type.BYTE -> "java/lang/Byte";
                case Type.SHORT -> "java/lang/Short";
                case Type.CHAR -> "java/lang/Character";
                case Type.INT -> "java/lang/Integer";
                case Type.LONG -> "java/lang/Long";
                case Type.FLOAT -> "java/lang/Float";
                case Type.DOUBLE -> "java/lang/Double";
                default -> throw new IllegalStateException("Not a primitive: " + prim);
            };
        }

        private static boolean isPrimitiveCompatibleReference(Type selectorPrim, String refInternalName) {
            return switch (refInternalName) {
                case "java/lang/Object",
                        "java/lang/Comparable",
                        "java/io/Serializable",
                        "java/lang/constant/Constable" -> true;
                case "java/lang/Number" ->
                    selectorPrim.getSort() != Type.BOOLEAN && selectorPrim.getSort() != Type.CHAR;
                case "java/lang/constant/ConstantDesc" ->
                    selectorPrim.getSort() == Type.INT
                            || selectorPrim.getSort() == Type.LONG
                            || selectorPrim.getSort() == Type.FLOAT
                            || selectorPrim.getSort() == Type.DOUBLE;
                default -> false;
            };
        }

        private void emitIntLabelEqHelper() {
            MethodVisitor mv =
                    super.visitMethod(helperAccess(), "$jabel$intLabelEq", "(Ljava/lang/Object;I)Z", null, null);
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

        private record EnumConstantRef(String enumInternalName, String constantName) {}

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

        private static void pushInt(MethodVisitor mv, int value) {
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

        private static String rewriteInternalName(String name) {
            return MATCH_EXCEPTION.equals(name) ? ILLEGAL_STATE_EXCEPTION : name;
        }

        private static String rewriteDescriptor(String desc) {
            return desc.contains(MATCH_EXCEPTION) ? desc.replace(MATCH_EXCEPTION, ILLEGAL_STATE_EXCEPTION) : desc;
        }
    }
}
