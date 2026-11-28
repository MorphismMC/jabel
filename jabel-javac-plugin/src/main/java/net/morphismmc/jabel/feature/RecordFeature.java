package net.morphismmc.jabel.feature;

import net.morphismmc.jabel.JabelConfig;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LanguageFeature;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.RecordComponentVisitor;
import org.objectweb.asm.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Lowers Java 16 {@code record} classes to standard Java 8 classes:
 * <ul>
 *   <li>Replaces superclass {@code java/lang/Record} with {@code java/lang/Object}</li>
 *   <li>Rewrites {@code super()} constructor invocation from {@code Record.<init>} to {@code Object.<init>}</li>
 *   <li>Strips the {@code Record} classfile attribute</li>
 *   <li>Expands {@code ObjectMethods.bootstrap} {@code invokedynamic} into static synthetic helper methods
 *       preserving exact JDK {@code ObjectMethods} semantics</li>
 * </ul>
 */
public final class RecordFeature implements LanguageFeature {

    private static final String RECORD_INTERNAL = "java/lang/Record";
    private static final String OBJECT_INTERNAL = "java/lang/Object";
    private static final String OBJECT_METHODS_INTERNAL = "java/lang/runtime/ObjectMethods";

    private static final Set<String> FEATURES = Set.of("RECORDS");
    private static final Set<String> PHANTOMS = Set.of(
            "java.lang.Record",
            "java.lang.runtime.ObjectMethods",
            "java.lang.invoke.TypeDescriptor",
            "java.lang.invoke.TypeDescriptor$OfField",
            "java.lang.invoke.TypeDescriptor$OfMethod"
    );

    @Override
    public String id() {
        return "records";
    }

    @Override
    public int introducedIn() {
        return 16;
    }

    @Override
    public int order() {
        return 200;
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
        return RECORD_INTERNAL.equals(metadata.superName())
                || metadata.hasRecordAttribute()
                || metadata.usesObjectMethodsIndy();
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        return new RecordClassVisitor(delegate, metadata.name());
    }

    private static final class RecordClassVisitor extends ClassVisitor {

        private record FieldGetter(String name, String owner, String fieldName, String descriptor) {
        }

        private final String thisClass;
        private boolean needsEqualsHelper;
        private boolean needsHashCodeHelper;
        private boolean needsToStringHelper;
        private String equalsDesc;
        private String hashCodeDesc;
        private String toStringDesc;
        private Type recordType;
        private List<FieldGetter> fieldGetters = List.of();

        RecordClassVisitor(ClassVisitor delegate, String thisClass) {
            super(Opcodes.ASM9, delegate);
            this.thisClass = thisClass;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            String newSuper = RECORD_INTERNAL.equals(superName) ? OBJECT_INTERNAL : superName;
            String newSignature = signature != null
                    ? signature.replace("L" + RECORD_INTERNAL + ";", "L" + OBJECT_INTERNAL + ";")
                    : null;
            int newAccess = access & ~Opcodes.ACC_RECORD;
            super.visit(version, newAccess, name, newSignature, newSuper, interfaces);
        }

        @Override
        public RecordComponentVisitor visitRecordComponent(String name, String descriptor, String signature) {
            // Strip Record attribute for Java 8 compatibility
            return null;
        }

        @Override
        public void visitAttribute(Attribute attribute) {
            if (!"Record".equals(attribute.type)) {
                super.visitAttribute(attribute);
            }
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            if (mv == null) {
                return null;
            }
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean isInterface) {
                    if (opcode == Opcodes.INVOKESPECIAL
                            && RECORD_INTERNAL.equals(owner)
                            && "<init>".equals(mName)
                            && "()V".equals(mDesc)) {
                        super.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT_INTERNAL, "<init>", "()V", false);
                    } else {
                        super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface);
                    }
                }

                @Override
                public void visitInvokeDynamicInsn(String indyName, String indyDesc, Handle bsm, Object... bsmArgs) {
                    if (OBJECT_METHODS_INTERNAL.equals(bsm.getOwner()) && "bootstrap".equals(bsm.getName())) {
                        parseBootstrapArgs(bsmArgs);
                        switch (indyName) {
                            case "equals" -> {
                                needsEqualsHelper = true;
                                equalsDesc = indyDesc;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, "$jabel$record$equals", indyDesc, false);
                                return;
                            }
                            case "hashCode" -> {
                                needsHashCodeHelper = true;
                                hashCodeDesc = indyDesc;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, "$jabel$record$hashCode", indyDesc, false);
                                return;
                            }
                            case "toString" -> {
                                needsToStringHelper = true;
                                toStringDesc = indyDesc;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, thisClass, "$jabel$record$toString", indyDesc, false);
                                return;
                            }
                            default -> throw new IllegalStateException("Unsupported ObjectMethods indy method: " + indyName);
                        }
                    }
                    super.visitInvokeDynamicInsn(indyName, indyDesc, bsm, bsmArgs);
                }
            };
        }

        private void parseBootstrapArgs(Object[] bsmArgs) {
            if (recordType != null) {
                return;
            }
            // bsmArgs[0] = record Type, bsmArgs[1] = ";"-joined names, bsmArgs[2..] = H_GETFIELD Handles
            this.recordType = (Type) bsmArgs[0];
            String namesJoined = (String) bsmArgs[1];
            String[] names = namesJoined.isEmpty() ? new String[0] : namesJoined.split(";");
            List<FieldGetter> getters = new ArrayList<>(bsmArgs.length - 2);
            for (int i = 2; i < bsmArgs.length; i++) {
                Handle h = (Handle) bsmArgs[i];
                String componentName = (i - 2) < names.length ? names[i - 2] : h.getName();
                getters.add(new FieldGetter(componentName, h.getOwner(), h.getName(), h.getDesc()));
            }
            this.fieldGetters = getters;
        }

        @Override
        public void visitEnd() {
            if (needsEqualsHelper) {
                emitEqualsHelper();
            }
            if (needsHashCodeHelper) {
                emitHashCodeHelper();
            }
            if (needsToStringHelper) {
                emitToStringHelper();
            }
            super.visitEnd();
        }

        private void emitEqualsHelper() {
            MethodVisitor mv = super.visitMethod(
                    Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    "$jabel$record$equals",
                    equalsDesc,
                    null,
                    null
            );
            mv.visitCode();

            String recordInternal = recordType.getInternalName();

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
                        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Objects", "equals",
                                "(Ljava/lang/Object;Ljava/lang/Object;)Z", false);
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

        private void emitHashCodeHelper() {
            MethodVisitor mv = super.visitMethod(
                    Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    "$jabel$record$hashCode",
                    hashCodeDesc,
                    null,
                    null
            );
            mv.visitCode();

            if (fieldGetters.isEmpty()) {
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
                mv.visitMaxs(0, 0);
                mv.visitEnd();
                return;
            }

            mv.visitInsn(Opcodes.ICONST_0);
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
                    case Type.BOOLEAN -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Boolean", "hashCode", "(Z)I", false);
                    case Type.BYTE -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Byte", "hashCode", "(B)I", false);
                    case Type.SHORT -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Short", "hashCode", "(S)I", false);
                    case Type.CHAR -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Character", "hashCode", "(C)I", false);
                    case Type.INT -> { /* already int */ }
                    case Type.LONG -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Long", "hashCode", "(J)I", false);
                    case Type.FLOAT -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "hashCode", "(F)I", false);
                    case Type.DOUBLE -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "hashCode", "(D)I", false);
                    default -> mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Objects", "hashCode", "(Ljava/lang/Object;)I", false);
                }
                if (i > 0) {
                    mv.visitInsn(Opcodes.IADD);
                }
            }
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private void emitToStringHelper() {
            MethodVisitor mv = super.visitMethod(
                    Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                    "$jabel$record$toString",
                    toStringDesc,
                    null,
                    null
            );
            mv.visitCode();

            String simpleName = simpleClassName(recordType.getInternalName());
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
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);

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
                    // Important: arrays (especially char[]) and objects must route to append(Object) to match ObjectMethods!
                    default -> "(Ljava/lang/Object;)Ljava/lang/StringBuilder;";
                };
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", appendDesc, false);
            }

            mv.visitLdcInsn("]");
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                    "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString",
                    "()Ljava/lang/String;", false);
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
}
