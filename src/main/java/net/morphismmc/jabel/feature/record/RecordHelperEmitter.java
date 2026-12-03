package net.morphismmc.jabel.feature.record;

import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Emits synthetic Java 8 helper methods ({@code $jabel$record$equals}, {@code $jabel$record$hashCode},
 * {@code $jabel$record$toString}) reproducing exact JDK {@code ObjectMethods.bootstrap} semantics.
 */
final class RecordHelperEmitter {

    record FieldGetter(String name, String owner, String fieldName, String descriptor) {}

    record BootstrapInfo(Type recordType, List<FieldGetter> fieldGetters) {}

    private RecordHelperEmitter() {}

    static BootstrapInfo parseBootstrapArgs(Object[] bsmArgs) {
        // bsmArgs[0] = record Type, bsmArgs[1] = ";"-joined names, bsmArgs[2..] = H_GETFIELD Handles
        Type recordType = (Type) bsmArgs[0];
        String namesJoined = (String) bsmArgs[1];
        String[] names = namesJoined.isEmpty() ? new String[0] : namesJoined.split(";");
        List<FieldGetter> getters = new ArrayList<>(bsmArgs.length - 2);
        for (int i = 2; i < bsmArgs.length; i++) {
            Handle h = (Handle) bsmArgs[i];
            String componentName = (i - 2) < names.length ? names[i - 2] : h.getName();
            getters.add(new FieldGetter(componentName, h.getOwner(), h.getName(), h.getDesc()));
        }
        return new BootstrapInfo(recordType, List.copyOf(getters));
    }

    static void emitEqualsHelper(ClassVisitor cv, String descriptor, BootstrapInfo info) {
        MethodVisitor mv = cv.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                "$jabel$record$equals",
                descriptor,
                null,
                null);
        if (mv == null) {
            return;
        }
        mv.visitCode();

        String recordInternal = info.recordType().getInternalName();
        List<FieldGetter> fieldGetters = info.fieldGetters();

        // if (self == other) return true;
        Label notSame = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitJumpInsn(Opcodes.IF_ACMPNE, notSame);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);

        // if (!(other instanceof RecordType)) return false;
        mv.visitLabel(notSame);
        Label isInstance = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, recordInternal);
        mv.visitJumpInsn(Opcodes.IFNE, isInstance);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);

        mv.visitLabel(isInstance);
        if (fieldGetters.isEmpty()) {
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            return;
        }

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, recordInternal);
        mv.visitVarInsn(Opcodes.ASTORE, 2);

        Label returnFalse = new Label();
        for (FieldGetter g : fieldGetters) {
            Type fieldType = Type.getType(g.descriptor());
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, g.owner(), g.fieldName(), g.descriptor());
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitFieldInsn(Opcodes.GETFIELD, g.owner(), g.fieldName(), g.descriptor());

            switch (fieldType.getSort()) {
                case Type.BOOLEAN, Type.BYTE, Type.SHORT, Type.CHAR, Type.INT ->
                    mv.visitJumpInsn(Opcodes.IF_ICMPNE, returnFalse);
                case Type.LONG -> {
                    mv.visitInsn(Opcodes.LCMP);
                    mv.visitJumpInsn(Opcodes.IFNE, returnFalse);
                }
                case Type.FLOAT -> {
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "compare", "(FF)I", false);
                    mv.visitJumpInsn(Opcodes.IFNE, returnFalse);
                }
                case Type.DOUBLE -> {
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "compare", "(DD)I", false);
                    mv.visitJumpInsn(Opcodes.IFNE, returnFalse);
                }
                default -> {
                    mv.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            "java/util/Objects",
                            "equals",
                            "(Ljava/lang/Object;Ljava/lang/Object;)Z",
                            false);
                    mv.visitJumpInsn(Opcodes.IFEQ, returnFalse);
                }
            }
        }

        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);

        mv.visitLabel(returnFalse);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    static void emitHashCodeHelper(ClassVisitor cv, String descriptor, BootstrapInfo info) {
        MethodVisitor mv = cv.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                "$jabel$record$hashCode",
                descriptor,
                null,
                null);
        if (mv == null) {
            return;
        }
        mv.visitCode();

        List<FieldGetter> fieldGetters = info.fieldGetters();
        if (fieldGetters.isEmpty()) {
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            return;
        }

        for (int i = 0; i < fieldGetters.size(); i++) {
            FieldGetter g = fieldGetters.get(i);
            if (i > 0) {
                mv.visitIntInsn(Opcodes.BIPUSH, 31);
                mv.visitInsn(Opcodes.IMUL);
            }
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, g.owner(), g.fieldName(), g.descriptor());
            Type fieldType = Type.getType(g.descriptor());
            switch (fieldType.getSort()) {
                case Type.BOOLEAN ->
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Boolean", "hashCode", "(Z)I", false);
                case Type.BYTE -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Byte", "hashCode", "(B)I", false);
                case Type.SHORT ->
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Short", "hashCode", "(S)I", false);
                case Type.CHAR ->
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Character", "hashCode", "(C)I", false);
                case Type.INT -> {
                    /* already int */
                }
                case Type.LONG -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Long", "hashCode", "(J)I", false);
                case Type.FLOAT ->
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "hashCode", "(F)I", false);
                case Type.DOUBLE ->
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "hashCode", "(D)I", false);
                default ->
                    mv.visitMethodInsn(
                            Opcodes.INVOKESTATIC, "java/util/Objects", "hashCode", "(Ljava/lang/Object;)I", false);
            }
            if (i > 0) {
                mv.visitInsn(Opcodes.IADD);
            }
        }
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    static void emitToStringHelper(ClassVisitor cv, String descriptor, BootstrapInfo info) {
        MethodVisitor mv = cv.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                "$jabel$record$toString",
                descriptor,
                null,
                null);
        if (mv == null) {
            return;
        }
        mv.visitCode();

        String simpleName = simpleClassName(info.recordType().getInternalName());
        List<FieldGetter> fieldGetters = info.fieldGetters();
        if (fieldGetters.isEmpty()) {
            mv.visitLdcInsn(simpleName + "[]");
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            return;
        }

        mv.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn(simpleName + "[");
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", false);

        for (int i = 0; i < fieldGetters.size(); i++) {
            FieldGetter g = fieldGetters.get(i);
            String prefix = (i == 0 ? "" : ", ") + g.name() + "=";
            mv.visitLdcInsn(prefix);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    "java/lang/StringBuilder",
                    "append",
                    "(Ljava/lang/String;)Ljava/lang/StringBuilder;",
                    false);

            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, g.owner(), g.fieldName(), g.descriptor());

            Type fieldType = Type.getType(g.descriptor());
            String appendDesc = switch (fieldType.getSort()) {
                case Type.BOOLEAN -> "(Z)Ljava/lang/StringBuilder;";
                case Type.CHAR -> "(C)Ljava/lang/StringBuilder;";
                case Type.BYTE, Type.SHORT, Type.INT -> "(I)Ljava/lang/StringBuilder;";
                case Type.LONG -> "(J)Ljava/lang/StringBuilder;";
                case Type.FLOAT -> "(F)Ljava/lang/StringBuilder;";
                case Type.DOUBLE -> "(D)Ljava/lang/StringBuilder;";
                // Important: arrays (especially char[]) and objects must route to append(Object) to match
                // ObjectMethods!
                default -> "(Ljava/lang/Object;)Ljava/lang/StringBuilder;";
            };
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", appendDesc, false);
        }

        mv.visitLdcInsn("]");
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "java/lang/StringBuilder",
                "append",
                "(Ljava/lang/String;)Ljava/lang/StringBuilder;",
                false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static String simpleClassName(String internalName) {
        int slash = internalName.lastIndexOf('/');
        String afterSlash = slash >= 0 ? internalName.substring(slash + 1) : internalName;
        int dollar = afterSlash.lastIndexOf('$');
        String simple = dollar >= 0 ? afterSlash.substring(dollar + 1) : afterSlash;
        int i = 0;
        while (i < simple.length() && Character.isDigit(simple.charAt(i))) {
            i++;
        }
        return i > 0 && i < simple.length() ? simple.substring(i) : simple;
    }
}
