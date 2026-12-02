package net.morphismmc.jabel.test;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.morphismmc.jabel.JabelPlugin;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Enforces the acyclic three-layer package DAG inside {@code jabel}:
 * {@code lowering} (pure ASM engine) &lt;- {@code feature} (language lowering rules) &amp;
 * {@code javac} (thin frontend reflection bridge).
 */
class ArchitectureBoundaryTest {

    private static final List<String> LOWERING_FORBIDDEN_TOKENS = List.of(
            "com/sun/tools/javac",
            "com.sun.tools.javac",
            "com/sun/source",
            "com.sun.source",
            "net/morphismmc/jabel/javac",
            "net.morphismmc.jabel.javac",
            "net/morphismmc/jabel/feature",
            "net.morphismmc.jabel.feature");

    private static final List<String> FEATURE_FORBIDDEN_TOKENS = List.of(
            "com/sun/tools/javac",
            "com.sun.tools.javac",
            "com/sun/source",
            "com.sun.source",
            "net/morphismmc/jabel/javac",
            "net.morphismmc.jabel.javac");

    @Test
    void loweringHasZeroJavacOrFeatureReferences() throws Exception {
        Path classesRoot = resolveMainClassesRoot();
        List<Path> loweringClasses = collectClassFiles(classesRoot.resolve("net/morphismmc/jabel/lowering"));
        assertTrue(
                loweringClasses.size() >= 4, "Expected at least 4 lowering classes, found " + loweringClasses.size());

        List<String> violations = scanConstantPoolAndBytecode(classesRoot, loweringClasses, LOWERING_FORBIDDEN_TOKENS);
        assertTrue(
                violations.isEmpty(),
                "lowering package must stay pure ASM with zero javac/feature dependencies:\n  "
                        + String.join("\n  ", violations));
    }

    @Test
    void featuresHaveZeroJavacReferences() throws Exception {
        Path classesRoot = resolveMainClassesRoot();
        List<Path> featureClasses = collectClassFiles(classesRoot.resolve("net/morphismmc/jabel/feature"));
        assertTrue(featureClasses.size() >= 9, "Expected at least 9 feature classes, found " + featureClasses.size());

        List<String> violations = scanConstantPoolAndBytecode(classesRoot, featureClasses, FEATURE_FORBIDDEN_TOKENS);
        assertTrue(
                violations.isEmpty(),
                "feature package must stay pure ASM with zero javac dependencies:\n  "
                        + String.join("\n  ", violations));
    }

    @Test
    void javacFrontendIsolatesInternalsAndNeverDependsOnFeatures() throws Exception {
        Path classesRoot = resolveMainClassesRoot();
        List<Path> javacClasses = collectClassFiles(classesRoot.resolve("net/morphismmc/jabel/javac"));
        assertTrue(
                javacClasses.size() >= 6, "Expected at least 6 javac frontend classes, found " + javacClasses.size());

        List<String> forbiddenBytecodeRefs = List.of("net/morphismmc/jabel/feature/", "com/sun/tools/javac/");

        List<String> violations = new ArrayList<>();
        for (Path classFile : javacClasses) {
            byte[] bytes = Files.readAllBytes(classFile);
            String relName = classesRoot.relativize(classFile).toString();
            ClassReader reader = new ClassReader(bytes);
            reader.accept(new ReferenceCheckingClassVisitor(relName, forbiddenBytecodeRefs, violations), 0);
        }

        assertTrue(
                violations.isEmpty(),
                "javac frontend classes must never depend on feature implementations or reference"
                        + " com.sun.tools.javac.* directly:\n"
                        + "  "
                        + String.join("\n  ", violations));
    }

    private static List<String> scanConstantPoolAndBytecode(
            Path classesRoot, List<Path> classFiles, List<String> forbiddenTokens) throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path classFile : classFiles) {
            byte[] bytes = Files.readAllBytes(classFile);
            String relName = classesRoot.relativize(classFile).toString();
            ClassReader reader = new ClassReader(bytes);

            char[] buf = new char[reader.getMaxStringLength()];
            for (int i = 1; i < reader.getItemCount(); i++) {
                int offset = reader.getItem(i);
                if (offset == 0) {
                    continue;
                }
                int tag = reader.readByte(offset - 1);
                if (tag == 1) { // CONSTANT_Utf8
                    int len = reader.readUnsignedShort(offset);
                    String text = new String(bytes, offset + 2, len, StandardCharsets.UTF_8);
                    checkTokens(relName + " [cp]", text, forbiddenTokens, violations);
                } else if (tag == 7 || tag == 8) { // CONSTANT_Class, CONSTANT_String
                    Object item = reader.readConst(i, buf);
                    if (item instanceof String text) {
                        checkTokens(relName + " [cp]", text, forbiddenTokens, violations);
                    }
                }
            }

            reader.accept(new ReferenceCheckingClassVisitor(relName, forbiddenTokens, violations), 0);
        }
        return violations;
    }

    private static Path resolveMainClassesRoot() throws Exception {
        Path root = Path.of(JabelPlugin.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        assertTrue(Files.isDirectory(root), "Expected main classes directory, got: " + root);
        return root;
    }

    private static List<Path> collectClassFiles(Path dir) throws IOException {
        assertTrue(Files.isDirectory(dir), "Expected package directory to exist: " + dir);
        List<Path> result = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".class"))
                    .forEach(result::add);
        }
        return result;
    }

    private static void checkTokens(String origin, String value, List<String> forbidden, List<String> violations) {
        if (value == null || value.isEmpty()) {
            return;
        }
        for (String token : forbidden) {
            if (value.contains(token)) {
                violations.add(origin + " references '" + token + "' in: " + value);
            }
        }
    }

    private static final class ReferenceCheckingClassVisitor extends ClassVisitor {
        private final String className;
        private final List<String> forbidden;
        private final List<String> violations;

        ReferenceCheckingClassVisitor(String className, List<String> forbidden, List<String> violations) {
            super(Opcodes.ASM9);
            this.className = className;
            this.forbidden = forbidden;
            this.violations = violations;
        }

        @Override
        public void visit(
                int version, int access, String name, String signature, String superName, String[] interfaces) {
            checkTokens(className + " [super]", superName, forbidden, violations);
            if (interfaces != null) {
                for (String iface : interfaces) {
                    checkTokens(className + " [interface]", iface, forbidden, violations);
                }
            }
        }

        @Override
        public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
            checkTokens(className + " [field " + name + "]", descriptor, forbidden, violations);
            return new FieldVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    checkTokens(className + " [field ann]", desc, forbidden, violations);
                    return null;
                }
            };
        }

        @Override
        public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
            checkTokens(className + " [method " + name + "]", descriptor, forbidden, violations);
            if (exceptions != null) {
                for (String ex : exceptions) {
                    checkTokens(className + " [throws " + name + "]", ex, forbidden, violations);
                }
            }
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitTypeInsn(int opcode, String type) {
                    checkTokens(className + " [" + name + " typeInsn]", type, forbidden, violations);
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                    checkTokens(className + " [" + name + " fieldInsn]", owner + " " + fDesc, forbidden, violations);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean isIface) {
                    checkTokens(className + " [" + name + " methodInsn]", owner + " " + mDesc, forbidden, violations);
                }

                @Override
                public void visitInvokeDynamicInsn(String iName, String iDesc, Handle bsm, Object... bsmArgs) {
                    checkTokens(
                            className + " [" + name + " indy]",
                            iDesc + " " + bsm.getOwner() + " " + bsm.getDesc(),
                            forbidden,
                            violations);
                    for (Object arg : bsmArgs) {
                        checkConst(name, arg);
                    }
                }

                @Override
                public void visitLdcInsn(Object value) {
                    if (value instanceof Type || value instanceof Handle || value instanceof ConstantDynamic) {
                        checkConst(name, value);
                    }
                }

                @Override
                public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                    checkTokens(className + " [" + name + " catch]", type, forbidden, violations);
                }

                @Override
                public void visitLocalVariable(
                        String vName, String vDesc, String vSig, Label start, Label end, int idx) {
                    checkTokens(className + " [" + name + " local]", vDesc, forbidden, violations);
                }

                private void checkConst(String methodName, Object value) {
                    if (value instanceof Type t) {
                        checkTokens(className + " [" + methodName + " type]", t.getDescriptor(), forbidden, violations);
                    } else if (value instanceof Handle h) {
                        checkTokens(
                                className + " [" + methodName + " handle]",
                                h.getOwner() + " " + h.getDesc(),
                                forbidden,
                                violations);
                    } else if (value instanceof ConstantDynamic cd) {
                        checkTokens(
                                className + " [" + methodName + " condy]",
                                cd.getDescriptor() + " "
                                        + cd.getBootstrapMethod().getOwner(),
                                forbidden,
                                violations);
                    }
                }
            };
        }
    }
}
