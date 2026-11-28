package net.morphismmc.jabel.lowering;

import org.objectweb.asm.Attribute;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.RecordComponentVisitor;
import org.objectweb.asm.Type;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Lightweight pre-scanned metadata about a class file prior to running the ASM lowering chain.
 */
public final class ClassMetadata {

    public record MethodKey(String name, String descriptor) {
    }

    private final int version;
    private final int access;
    private final String name;
    private final String superName;
    private final List<String> interfaces;
    private final Set<MethodKey> privateInterfaceMethods;
    private final boolean hasRecordAttribute;
    private final boolean hasPermittedSubclassesAttribute;
    private final boolean usesObjectMethodsIndy;
    private final boolean usesSwitchBootstrapsIndy;
    private final boolean usesExactConversionsSupport;
    private final boolean referencesMatchException;
    private final int staticMainArgsAccess;
    private final int instanceMainArgsAccess;
    private final int staticMainNoArgsAccess;
    private final int instanceMainNoArgsAccess;
    private final boolean hasNonPrivateNoArgConstructor;

    private ClassMetadata(
            int version,
            int access,
            String name,
            String superName,
            List<String> interfaces,
            Set<MethodKey> privateInterfaceMethods,
            boolean hasRecordAttribute,
            boolean hasPermittedSubclassesAttribute,
            boolean usesObjectMethodsIndy,
            boolean usesSwitchBootstrapsIndy,
            boolean usesExactConversionsSupport,
            boolean referencesMatchException,
            int staticMainArgsAccess,
            int instanceMainArgsAccess,
            int staticMainNoArgsAccess,
            int instanceMainNoArgsAccess,
            boolean hasNonPrivateNoArgConstructor
    ) {
        this.version = version;
        this.access = access;
        this.name = name;
        this.superName = superName;
        this.interfaces = interfaces;
        this.privateInterfaceMethods = Collections.unmodifiableSet(privateInterfaceMethods);
        this.hasRecordAttribute = hasRecordAttribute;
        this.hasPermittedSubclassesAttribute = hasPermittedSubclassesAttribute;
        this.usesObjectMethodsIndy = usesObjectMethodsIndy;
        this.usesSwitchBootstrapsIndy = usesSwitchBootstrapsIndy;
        this.usesExactConversionsSupport = usesExactConversionsSupport;
        this.referencesMatchException = referencesMatchException;
        this.staticMainArgsAccess = staticMainArgsAccess;
        this.instanceMainArgsAccess = instanceMainArgsAccess;
        this.staticMainNoArgsAccess = staticMainNoArgsAccess;
        this.instanceMainNoArgsAccess = instanceMainNoArgsAccess;
        this.hasNonPrivateNoArgConstructor = hasNonPrivateNoArgConstructor;
    }

    public static ClassMetadata scan(byte[] classBytes) {
        ClassReader reader = new ClassReader(classBytes);
        Scanner scanner = new Scanner();
        reader.accept(scanner, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return scanner.build();
    }

    public int version() {
        return version;
    }

    public int access() {
        return access;
    }

    public String name() {
        return name;
    }

    public String superName() {
        return superName;
    }

    public List<String> interfaces() {
        return interfaces;
    }

    public boolean isInterface() {
        return (access & Opcodes.ACC_INTERFACE) != 0;
    }

    public Set<MethodKey> privateInterfaceMethods() {
        return privateInterfaceMethods;
    }

    public boolean hasRecordAttribute() {
        return hasRecordAttribute;
    }

    public boolean hasPermittedSubclassesAttribute() {
        return hasPermittedSubclassesAttribute;
    }

    public boolean usesObjectMethodsIndy() {
        return usesObjectMethodsIndy;
    }

    public boolean usesSwitchBootstrapsIndy() {
        return usesSwitchBootstrapsIndy;
    }

    public boolean usesExactConversionsSupport() {
        return usesExactConversionsSupport;
    }

    public boolean referencesMatchException() {
        return referencesMatchException;
    }

    public int staticMainArgsAccess() {
        return staticMainArgsAccess;
    }

    public int instanceMainArgsAccess() {
        return instanceMainArgsAccess;
    }

    public int staticMainNoArgsAccess() {
        return staticMainNoArgsAccess;
    }

    public int instanceMainNoArgsAccess() {
        return instanceMainNoArgsAccess;
    }

    public boolean hasNonPrivateNoArgConstructor() {
        return hasNonPrivateNoArgConstructor;
    }

    private static final class Scanner extends ClassVisitor {

        private static final String MATCH_EXCEPTION = "java/lang/MatchException";

        private int version;
        private int access;
        private String name;
        private String superName;
        private List<String> interfaces = Collections.emptyList();
        private final Set<MethodKey> privateInterfaceMethods = new LinkedHashSet<>();
        private boolean hasRecordAttribute;
        private boolean hasPermittedSubclassesAttribute;
        private boolean usesObjectMethodsIndy;
        private boolean usesSwitchBootstrapsIndy;
        private boolean usesExactConversionsSupport;
        private boolean referencesMatchException;
        private int staticMainArgsAccess = -1;
        private int instanceMainArgsAccess = -1;
        private int staticMainNoArgsAccess = -1;
        private int instanceMainNoArgsAccess = -1;
        private boolean hasNonPrivateNoArgConstructor;

        Scanner() {
            super(Opcodes.ASM9);
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            this.version = version;
            this.access = access;
            this.name = name;
            this.superName = superName;
            this.interfaces = interfaces == null ? Collections.emptyList() : List.of(interfaces);
        }

        @Override
        public RecordComponentVisitor visitRecordComponent(String name, String descriptor, String signature) {
            hasRecordAttribute = true;
            return null;
        }

        @Override
        public void visitPermittedSubclass(String permittedSubclass) {
            hasPermittedSubclassesAttribute = true;
        }

        @Override
        public void visitAttribute(Attribute attribute) {
            if ("Record".equals(attribute.type)) {
                hasRecordAttribute = true;
            } else if ("PermittedSubclasses".equals(attribute.type)) {
                hasPermittedSubclassesAttribute = true;
            }
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            if ((this.access & Opcodes.ACC_INTERFACE) != 0
                    && (access & Opcodes.ACC_PRIVATE) != 0
                    && !"<clinit>".equals(name)) {
                privateInterfaceMethods.add(new MethodKey(name, descriptor));
            }
            if ("main".equals(name)) {
                boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
                if ("([Ljava/lang/String;)V".equals(descriptor)) {
                    if (isStatic) {
                        if (staticMainArgsAccess == -1) {
                            staticMainArgsAccess = access;
                        }
                    } else if (instanceMainArgsAccess == -1) {
                        instanceMainArgsAccess = access;
                    }
                } else if ("()V".equals(descriptor)) {
                    if (isStatic) {
                        if (staticMainNoArgsAccess == -1) {
                            staticMainNoArgsAccess = access;
                        }
                    } else if (instanceMainNoArgsAccess == -1) {
                        instanceMainNoArgsAccess = access;
                    }
                }
            } else if ("<init>".equals(name) && "()V".equals(descriptor) && (access & Opcodes.ACC_PRIVATE) == 0) {
                hasNonPrivateNoArgConstructor = true;
            }
            if (exceptions != null && Arrays.asList(exceptions).contains(MATCH_EXCEPTION)) {
                referencesMatchException = true;
            }
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitTypeInsn(int opcode, String type) {
                    if (MATCH_EXCEPTION.equals(type)) {
                        referencesMatchException = true;
                    }
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                    if (MATCH_EXCEPTION.equals(owner)) {
                        referencesMatchException = true;
                    } else if ("java/lang/runtime/ExactConversionsSupport".equals(owner)) {
                        usesExactConversionsSupport = true;
                    }
                }

                @Override
                public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                    if (MATCH_EXCEPTION.equals(type)) {
                        referencesMatchException = true;
                    }
                }

                @Override
                public void visitLdcInsn(Object value) {
                    if (value instanceof Type t && MATCH_EXCEPTION.equals(t.getInternalName())) {
                        referencesMatchException = true;
                    } else if (value instanceof ConstantDynamic cd) {
                        scanBsm(cd.getBootstrapMethod());
                    }
                }

                @Override
                public void visitInvokeDynamicInsn(String name, String descriptor, Handle bsm, Object... bsmArgs) {
                    scanBsm(bsm);
                }
            };
        }

        private void scanBsm(Handle bsm) {
            if (bsm == null) {
                return;
            }
            if ("java/lang/runtime/ObjectMethods".equals(bsm.getOwner())) {
                usesObjectMethodsIndy = true;
            } else if ("java/lang/runtime/SwitchBootstraps".equals(bsm.getOwner())) {
                usesSwitchBootstrapsIndy = true;
            }
        }

        ClassMetadata build() {
            return new ClassMetadata(
                    version,
                    access,
                    name,
                    superName,
                    interfaces,
                    privateInterfaceMethods,
                    hasRecordAttribute,
                    hasPermittedSubclassesAttribute,
                    usesObjectMethodsIndy,
                    usesSwitchBootstrapsIndy,
                    usesExactConversionsSupport,
                    referencesMatchException,
                    staticMainArgsAccess,
                    instanceMainArgsAccess,
                    staticMainNoArgsAccess,
                    instanceMainNoArgsAccess,
                    hasNonPrivateNoArgConstructor
            );
        }
    }
}
