package net.morphismmc.jabel.feature.record;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.morphismmc.jabel.feature.LanguageFeature;
import net.morphismmc.jabel.feature.record.RecordHelperEmitter.BootstrapInfo;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.LogLevel;
import net.morphismmc.jabel.lowering.BytecodeLowerer;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.RecordComponentVisitor;
import org.objectweb.asm.Type;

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
public final class RecordFeature implements LanguageFeature, BytecodeLowerer {

    private static final String RECORD_INTERNAL = "java/lang/Record";
    private static final String OBJECT_INTERNAL = "java/lang/Object";
    private static final String OBJECT_METHODS_INTERNAL = "java/lang/runtime/ObjectMethods";

    private static final Set<String> FEATURES = Set.of("RECORDS");
    private static final Set<String> PHANTOMS = Set.of(
            "java.lang.Record",
            "java.lang.runtime.ObjectMethods",
            "java.lang.invoke.TypeDescriptor",
            "java.lang.invoke.TypeDescriptor$OfField",
            "java.lang.invoke.TypeDescriptor$OfMethod");

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }

    @Override
    public Set<String> phantomSymbols() {
        return PHANTOMS;
    }

    @Override
    public BytecodeLowerer lowerer() {
        return this;
    }

    @Override
    public boolean needsLowering(ClassMetadata metadata, LoweringContext context) {
        return RECORD_INTERNAL.equals(metadata.superName())
                || metadata.hasAttribute("Record")
                || metadata.referencesClass(OBJECT_METHODS_INTERNAL)
                || metadata.referencesType(RECORD_INTERNAL);
    }

    @Override
    public boolean requiresFrameComputation() {
        return true;
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        return new RecordClassVisitor(delegate, metadata.name(), context.logger());
    }

    private static final class RecordClassVisitor extends ClassVisitor {

        private final String thisClass;
        private final JabelLogger logger;
        private @Nullable String equalsDesc;
        private @Nullable String hashCodeDesc;
        private @Nullable String toStringDesc;
        private @Nullable BootstrapInfo bootstrapInfo;

        RecordClassVisitor(ClassVisitor delegate, String thisClass, JabelLogger logger) {
            super(Opcodes.ASM9, delegate);
            this.thisClass = thisClass;
            this.logger = logger;
        }

        @Override
        public void visit(
                int version,
                int access,
                String name,
                @Nullable String signature,
                String superName,
                String[] interfaces) {
            int newAccess = access & ~Opcodes.ACC_RECORD;
            super.visit(
                    version, newAccess, name, rewriteDescriptor(signature), rewriteInternalName(superName), interfaces);
        }

        @Override
        public @Nullable FieldVisitor visitField(
                int access, String name, String descriptor, @Nullable String signature, @Nullable Object value) {
            return super.visitField(access, name, rewriteDescriptor(descriptor), rewriteDescriptor(signature), value);
        }

        @Override
        public @Nullable RecordComponentVisitor visitRecordComponent(String name, String descriptor, String signature) {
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
        public @Nullable MethodVisitor visitMethod(
                int access, String name, String descriptor, @Nullable String signature, String[] exceptions) {
            MethodVisitor mv = super.visitMethod(
                    access, name, rewriteDescriptor(descriptor), rewriteDescriptor(signature), exceptions);
            if (mv == null) {
                return null;
            }
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitTypeInsn(int opcode, String type) {
                    super.visitTypeInsn(opcode, rewriteInternalName(type));
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                    super.visitFieldInsn(opcode, rewriteInternalName(owner), fName, rewriteDescriptor(fDesc));
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean isInterface) {
                    // Also covers record super(): INVOKESPECIAL java/lang/Record.<init> -> Object.<init>
                    super.visitMethodInsn(
                            opcode, rewriteInternalName(owner), mName, rewriteDescriptor(mDesc), isInterface);
                }

                @Override
                public void visitLdcInsn(Object value) {
                    super.visitLdcInsn(rewriteConstant(value));
                }

                @Override
                public void visitLocalVariable(
                        String lName, String lDesc, @Nullable String lSignature, Label start, Label end, int index) {
                    super.visitLocalVariable(
                            lName, rewriteDescriptor(lDesc), rewriteDescriptor(lSignature), start, end, index);
                }

                @Override
                public void visitMultiANewArrayInsn(String desc, int numDimensions) {
                    super.visitMultiANewArrayInsn(rewriteDescriptor(desc), numDimensions);
                }

                @Override
                public void visitInvokeDynamicInsn(String indyName, String indyDesc, Handle bsm, Object... bsmArgs) {
                    if (OBJECT_METHODS_INTERNAL.equals(bsm.getOwner()) && "bootstrap".equals(bsm.getName())) {
                        if (bootstrapInfo == null) {
                            bootstrapInfo = RecordHelperEmitter.parseBootstrapArgs(bsmArgs);
                        }
                        switch (indyName) {
                            case "equals" -> {
                                equalsDesc = indyDesc;
                                super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC, thisClass, "$jabel$record$equals", indyDesc, false);
                                return;
                            }
                            case "hashCode" -> {
                                hashCodeDesc = indyDesc;
                                super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC, thisClass, "$jabel$record$hashCode", indyDesc, false);
                                return;
                            }
                            case "toString" -> {
                                toStringDesc = indyDesc;
                                super.visitMethodInsn(
                                        Opcodes.INVOKESTATIC, thisClass, "$jabel$record$toString", indyDesc, false);
                                return;
                            }
                            default ->
                                throw new IllegalStateException("Unsupported ObjectMethods indy method: " + indyName);
                        }
                    }
                    super.visitInvokeDynamicInsn(
                            indyName,
                            rewriteNonNullDescriptor(indyDesc),
                            rewriteHandle(bsm),
                            rewriteConstants(bsmArgs));
                }
            };
        }

        @Override
        public void visitEnd() {
            if (bootstrapInfo != null) {
                if (equalsDesc != null) {
                    RecordHelperEmitter.emitEqualsHelper(cv, equalsDesc, bootstrapInfo);
                }
                if (hashCodeDesc != null) {
                    RecordHelperEmitter.emitHashCodeHelper(cv, hashCodeDesc, bootstrapInfo);
                }
                if (toStringDesc != null) {
                    RecordHelperEmitter.emitToStringHelper(cv, toStringDesc, bootstrapInfo);
                }
            }
            if (logger.isEnabled(LogLevel.TRACE)) {
                List<String> helpers = new ArrayList<>(3);
                if (bootstrapInfo != null) {
                    if (equalsDesc != null) {
                        helpers.add("$jabel$record$equals");
                    }
                    if (hashCodeDesc != null) {
                        helpers.add("$jabel$record$hashCode");
                    }
                    if (toStringDesc != null) {
                        helpers.add("$jabel$record$toString");
                    }
                }
                logger.trace("RecordFeature: lowered {} (helpers=[{}])", thisClass, String.join(", ", helpers));
            }
            super.visitEnd();
        }

        private static String rewriteInternalName(String internalName) {
            if (RECORD_INTERNAL.equals(internalName)) {
                return OBJECT_INTERNAL;
            }
            return internalName.startsWith("[") ? rewriteNonNullDescriptor(internalName) : internalName;
        }

        private static String rewriteNonNullDescriptor(String desc) {
            return desc.replace("L" + RECORD_INTERNAL + ";", "L" + OBJECT_INTERNAL + ";");
        }

        private static @Nullable String rewriteDescriptor(@Nullable String desc) {
            return desc == null ? null : rewriteNonNullDescriptor(desc);
        }

        private static Type rewriteType(Type type) {
            return switch (type.getSort()) {
                case Type.OBJECT ->
                    RECORD_INTERNAL.equals(type.getInternalName()) ? Type.getObjectType(OBJECT_INTERNAL) : type;
                case Type.ARRAY, Type.METHOD -> Type.getType(rewriteNonNullDescriptor(type.getDescriptor()));
                default -> type;
            };
        }

        private static Handle rewriteHandle(Handle handle) {
            String newOwner = rewriteInternalName(handle.getOwner());
            String newDesc = rewriteNonNullDescriptor(handle.getDesc());
            if (newOwner.equals(handle.getOwner()) && newDesc.equals(handle.getDesc())) {
                return handle;
            }
            return new Handle(handle.getTag(), newOwner, handle.getName(), newDesc, handle.isInterface());
        }

        private static Object[] rewriteConstants(Object[] values) {
            Object[] rewritten = new Object[values.length];
            for (int i = 0; i < values.length; i++) {
                rewritten[i] = rewriteConstant(values[i]);
            }
            return rewritten;
        }

        private static Object rewriteConstant(Object constant) {
            if (constant instanceof Type type) {
                return rewriteType(type);
            }
            if (constant instanceof Handle handle) {
                return rewriteHandle(handle);
            }
            if (constant instanceof ConstantDynamic condy) {
                Object[] args = new Object[condy.getBootstrapMethodArgumentCount()];
                for (int i = 0; i < args.length; i++) {
                    args[i] = rewriteConstant(condy.getBootstrapMethodArgument(i));
                }
                return new ConstantDynamic(
                        condy.getName(),
                        rewriteNonNullDescriptor(condy.getDescriptor()),
                        rewriteHandle(condy.getBootstrapMethod()),
                        args);
            }
            return constant;
        }
    }
}
