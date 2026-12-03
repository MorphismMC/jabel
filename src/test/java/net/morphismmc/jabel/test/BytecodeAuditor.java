package net.morphismmc.jabel.test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ClassReader;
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
 * Tier 2 static bytecode auditor verifying that lowered {@code .class} files contain zero Java 9+
 * classfile versions, attributes, constant-pool entries, or forbidden platform class references.
 */
public final class BytecodeAuditor {

    private static final Set<String> FORBIDDEN_TYPES = Set.of(
            "java/lang/Record",
            "java/lang/runtime/ObjectMethods",
            "java/lang/runtime/SwitchBootstraps",
            "java/lang/runtime/ExactConversionsSupport",
            "java/lang/MatchException",
            "java/lang/Enum$EnumDesc",
            "java/lang/constant/ClassDesc",
            "java/lang/constant/ConstantDesc",
            "java/lang/constant/DynamicConstantDesc",
            "java/lang/constant/DirectMethodHandleDesc",
            "java/lang/constant/DirectMethodHandleDesc$Kind",
            "java/lang/constant/MethodHandleDesc",
            "java/lang/constant/MethodTypeDesc",
            "java/lang/invoke/ConstantBootstraps",
            "java/lang/invoke/TypeDescriptor",
            "java/lang/invoke/TypeDescriptor$OfField",
            "java/lang/invoke/TypeDescriptor$OfMethod",
            "java/lang/invoke/StringConcatFactory");

    private BytecodeAuditor() {}

    public static void auditJava8Strict(String className, byte[] bytes, boolean allowPermittedSubclasses) {
        List<String> violations = collectViolations(className, bytes, allowPermittedSubclasses);
        if (!violations.isEmpty()) {
            throw new AssertionError(
                    "Bytecode audit failed for " + className + ":\n - " + String.join("\n - ", violations));
        }
    }

    public static List<String> collectViolations(String className, byte[] bytes, boolean allowPermittedSubclasses) {
        List<String> violations = new ArrayList<>();
        ClassReader reader = new ClassReader(bytes);

        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    private boolean isInterface;

                    @Override
                    public void visit(
                            int version,
                            int access,
                            String name,
                            String signature,
                            String superName,
                            String[] interfaces) {
                        int major = version & 0xFFFF;
                        if (major > Opcodes.V1_8) {
                            violations.add("Classfile major version is " + major + " (> 52)");
                        }
                        this.isInterface = (access & Opcodes.ACC_INTERFACE) != 0;
                        checkTypeName("superName", superName);
                        checkSignature("classSignature", signature);
                        if (interfaces != null) {
                            for (String itf : interfaces) {
                                checkTypeName("interface", itf);
                            }
                        }
                    }

                    @Override
                    public void visitInnerClass(String name, String outerName, String innerName, int access) {
                        checkTypeName("innerClass", name);
                        checkTypeName("outerClass", outerName);
                    }

                    @Override
                    public void visitNestHost(String nestHost) {
                        violations.add("Unexpected NestHost attribute: " + nestHost);
                    }

                    @Override
                    public void visitNestMember(String nestMember) {
                        violations.add("Unexpected NestMember attribute: " + nestMember);
                    }

                    @Override
                    public void visitPermittedSubclass(String permittedSubclass) {
                        if (!allowPermittedSubclasses) {
                            violations.add("Unexpected PermittedSubclasses entry: " + permittedSubclass);
                        }
                    }

                    @Override
                    public RecordComponentVisitor visitRecordComponent(
                            String name, String descriptor, String signature) {
                        violations.add("Unexpected Record component attribute: " + name);
                        return null;
                    }

                    @Override
                    public void visitAttribute(Attribute attribute) {
                        if ("Record".equals(attribute.type)) {
                            violations.add("Unexpected raw Record attribute");
                        } else if ("PermittedSubclasses".equals(attribute.type) && !allowPermittedSubclasses) {
                            violations.add("Unexpected raw PermittedSubclasses attribute");
                        }
                    }

                    @Override
                    public FieldVisitor visitField(
                            int access, String name, String descriptor, String signature, Object value) {
                        checkDescriptor("field " + name, descriptor);
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            int access, String name, String descriptor, String signature, String[] exceptions) {
                        if (isInterface && (access & Opcodes.ACC_PRIVATE) != 0) {
                            violations.add("Illegal private interface method: " + name + descriptor);
                        }
                        checkDescriptor("method " + name, descriptor);
                        if (exceptions != null) {
                            for (String ex : exceptions) {
                                checkTypeName("throws", ex);
                            }
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitTypeInsn(int opcode, String type) {
                                checkTypeName("typeInsn", type);
                            }

                            @Override
                            public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                                checkTypeName("fieldOwner", owner);
                                checkDescriptor("fieldInsn", fDesc);
                            }

                            @Override
                            public void visitMethodInsn(
                                    int opcode, String owner, String mName, String mDesc, boolean itf) {
                                checkTypeName("methodOwner", owner);
                                checkDescriptor("methodInsn", mDesc);
                            }

                            @Override
                            public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                                if (type != null) {
                                    checkTypeName("catchType", type);
                                }
                            }

                            @Override
                            public void visitLdcInsn(Object value) {
                                checkConstant("ldc", value);
                            }

                            @Override
                            public void visitInvokeDynamicInsn(
                                    String indyName, String indyDesc, Handle bsm, Object... bsmArgs) {
                                checkDescriptor("indyDesc", indyDesc);
                                checkConstant("bsm", bsm);
                                for (Object arg : bsmArgs) {
                                    checkConstant("bsmArg", arg);
                                }
                            }
                        };
                    }

                    private void checkConstant(String where, Object value) {
                        if (value instanceof Type t) {
                            checkType(where, t);
                        } else if (value instanceof Handle h) {
                            checkTypeName(where + ".owner", h.getOwner());
                            checkDescriptor(where + ".desc", h.getDesc());
                        } else if (value instanceof ConstantDynamic cd) {
                            violations.add("Unexpected ConstantDynamic in " + where + ": " + cd.getName() + " "
                                    + cd.getDescriptor());
                            checkConstant(where + ".bsm", cd.getBootstrapMethod());
                            for (int i = 0; i < cd.getBootstrapMethodArgumentCount(); i++) {
                                checkConstant(where + ".arg", cd.getBootstrapMethodArgument(i));
                            }
                        }
                    }

                    private void checkType(String where, Type t) {
                        switch (t.getSort()) {
                            case Type.OBJECT -> checkTypeName(where, t.getInternalName());
                            case Type.ARRAY -> checkType(where, t.getElementType());
                            case Type.METHOD -> {
                                checkType(where, t.getReturnType());
                                for (Type arg : t.getArgumentTypes()) {
                                    checkType(where, arg);
                                }
                            }
                            default -> {}
                        }
                    }

                    private void checkDescriptor(String where, String desc) {
                        if (desc != null) {
                            checkType(where, Type.getType(desc));
                        }
                    }

                    private void checkTypeName(String where, String internalName) {
                        if (internalName != null && FORBIDDEN_TYPES.contains(internalName)) {
                            violations.add("Forbidden type reference in " + where + ": " + internalName);
                        }
                    }

                    private void checkSignature(String where, String signature) {
                        if (signature == null) {
                            return;
                        }
                        for (String forbidden : FORBIDDEN_TYPES) {
                            if (signature.contains("L" + forbidden + ";")
                                    || signature.contains("L" + forbidden + "<")) {
                                violations.add("Forbidden type reference in " + where + ": " + forbidden);
                            }
                        }
                    }
                },
                0);

        return violations;
    }
}
