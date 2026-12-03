package net.morphismmc.jabel.feature.pattern;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.morphismmc.jabel.feature.LanguageFeature;
import net.morphismmc.jabel.feature.pattern.SwitchBootstrapEmitter.SwitchKind;
import net.morphismmc.jabel.feature.pattern.SwitchBootstrapEmitter.SynthesizedSwitch;
import net.morphismmc.jabel.lowering.BytecodeLowerer;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Lowers Java 21 pattern matching {@code switch}, record patterns, and Java 25 primitive type patterns
 * (JEP 441/440/507) in a single pass:
 * <ul>
 *   <li>Expands {@code SwitchBootstraps.typeSwitch} and {@code SwitchBootstraps.enumSwitch} {@code invokedynamic}
 *       into synthetic static methods inside the enclosing class</li>
 *   <li>Lowers {@code ExactConversionsSupport} invocations (from both {@code instanceof} and {@code switch})
 *       into self-contained static synthetic helper methods ({@code $jabel$exact$*})</li>
 *   <li>Rewrites {@code java/lang/MatchException} references to {@code java/lang/IllegalStateException}</li>
 * </ul>
 */
public final class PatternMatchingFeature implements LanguageFeature, BytecodeLowerer {

    private static final String SWITCH_BOOTSTRAPS = "java/lang/runtime/SwitchBootstraps";
    private static final String EXACT_CONVERSIONS_SUPPORT = "java/lang/runtime/ExactConversionsSupport";
    private static final String MATCH_EXCEPTION = "java/lang/MatchException";
    private static final String ILLEGAL_STATE_EXCEPTION = "java/lang/IllegalStateException";

    private static final Set<String> FEATURES =
            Set.of("CASE_NULL", "PATTERN_SWITCH", "RECORD_PATTERNS", "PRIMITIVE_PATTERNS");

    private static final Set<String> PHANTOMS = Set.of(
            "java.lang.runtime.SwitchBootstraps",
            "java.lang.runtime.ExactConversionsSupport",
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

    private static final Set<String> PHANTOM_INNER_CLASSES = PHANTOMS.stream()
            .filter(name -> name.contains("$"))
            .map(name -> name.replace('.', '/'))
            .collect(Collectors.toUnmodifiableSet());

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
        return metadata.referencesClass(SWITCH_BOOTSTRAPS)
                || metadata.referencesClass(EXACT_CONVERSIONS_SUPPORT)
                || metadata.referencesType(MATCH_EXCEPTION);
    }

    @Override
    public boolean requiresFrameComputation() {
        return true;
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        return new PatternMatchingClassVisitor(delegate, metadata.name(), metadata.isInterface());
    }

    private static final class PatternMatchingClassVisitor extends ClassVisitor {

        private final String thisClass;
        private final boolean isInterface;
        private final List<SynthesizedSwitch> synthesized = new ArrayList<>();
        private final Map<String, String> requestedExactHelpers = new LinkedHashMap<>();
        private int counter;

        PatternMatchingClassVisitor(ClassVisitor delegate, String thisClass, boolean isInterface) {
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
                    if (opcode == Opcodes.INVOKESTATIC && EXACT_CONVERSIONS_SUPPORT.equals(owner)) {
                        requestedExactHelpers.putIfAbsent(mName, mDesc);
                        super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                thisClass,
                                ExactConversionEmitter.HELPER_PREFIX + mName,
                                mDesc,
                                isInterface);
                        return;
                    }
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
            if (!synthesized.isEmpty()) {
                new SwitchBootstrapEmitter(cv, thisClass, isInterface, requestedExactHelpers::putIfAbsent)
                        .emitAll(synthesized);
            }
            if (!requestedExactHelpers.isEmpty()) {
                new ExactConversionEmitter(cv, thisClass, isInterface).emitAll(requestedExactHelpers);
            }
            super.visitEnd();
        }

        private static String rewriteInternalName(String name) {
            return MATCH_EXCEPTION.equals(name) ? ILLEGAL_STATE_EXCEPTION : name;
        }

        private static String rewriteDescriptor(String desc) {
            return desc.contains(MATCH_EXCEPTION) ? desc.replace(MATCH_EXCEPTION, ILLEGAL_STATE_EXCEPTION) : desc;
        }
    }
}
