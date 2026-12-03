package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Verifies that tests execute on a genuine Java 8 HotSpot runtime and that every compiled
 * {@code .class} file in both {@code main} and {@code test} outputs is strict Java 8 ({@code v52})
 * bytecode with zero Java 9+ attributes or platform type references.
 */
class Java8ComplianceTest {

    private static final int CLASSFILE_MAGIC = 0xCAFEBABE;
    private static final int JAVA_8_MAJOR = 52;
    private static final int ACC_PRIVATE = 0x0002;
    private static final int ACC_INTERFACE = 0x0200;

    private static final Set<String> FORBIDDEN_ATTRIBUTES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "Record",
            "PermittedSubclasses",
            "NestHost",
            "NestMembers",
            "Module",
            "ModulePackages",
            "ModuleMainClass")));

    private static final Set<String> FORBIDDEN_TYPES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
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
            "java/lang/invoke/StringConcatFactory")));

    @Test
    void runsOnGenuineJava8Runtime() {
        assertEquals("1.8", System.getProperty("java.specification.version"));
        assertThrows(ClassNotFoundException.class, () -> Class.forName("java.lang.StackWalker"));
    }

    @Test
    void mainClassesAreStrictJava8Bytecode() throws Exception {
        int audited = auditClassesDir(classesDirOf(ModernSyntaxFixture.class));
        assertTrue(audited > 0, "Expected compiled main .class files to audit");
    }

    @Test
    void testClassesAreStrictJava8Bytecode() throws Exception {
        int audited = auditClassesDir(classesDirOf(Java8ComplianceTest.class));
        assertTrue(audited > 0, "Expected compiled test .class files to audit");
    }

    private static Path classesDirOf(Class<?> anchor) throws URISyntaxException {
        return Paths.get(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private static int auditClassesDir(Path root) throws IOException {
        List<Path> classFiles;
        try (var stream = Files.walk(root)) {
            classFiles = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".class"))
                    .sorted()
                    .collect(Collectors.toList());
        }

        var violations = new ArrayList<String>();
        for (var classFile : classFiles) {
            var relative = root.relativize(classFile).toString().replace('\\', '/');
            auditClassfile(relative, Files.readAllBytes(classFile), violations);
        }
        if (!violations.isEmpty()) {
            fail("Java 8 bytecode compliance failed:\n - " + String.join("\n - ", violations));
        }
        return classFiles.size();
    }

    private static void auditClassfile(String name, byte[] bytes, List<String> violations) throws IOException {
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int magic = in.readInt();
            if (magic != CLASSFILE_MAGIC) {
                violations.add(name + ": invalid classfile magic 0x" + Integer.toHexString(magic));
                return;
            }
            int minor = in.readUnsignedShort();
            int major = in.readUnsignedShort();
            if (major > JAVA_8_MAJOR) {
                violations.add(name + ": classfile version " + major + "." + minor + " exceeds Java 8 (52)");
            }

            int cpCount = in.readUnsignedShort();
            var utf8 = new String[cpCount];
            var classNameIndices = new ArrayList<Integer>();
            var descriptorIndices = new ArrayList<Integer>();

            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> utf8[i] = in.readUTF(); // CONSTANT_Utf8
                    case 3, 4 -> in.readInt(); // Integer, Float
                    case 5, 6 -> { // Long, Double (occupy two slots)
                        in.readLong();
                        i++;
                    }
                    case 7 -> classNameIndices.add(in.readUnsignedShort()); // CONSTANT_Class
                    case 8 -> in.readUnsignedShort(); // CONSTANT_String (ignore literal contents)
                    case 9, 10, 11, 18 -> { // Fieldref, Methodref, InterfaceMethodref, InvokeDynamic
                        in.readUnsignedShort();
                        in.readUnsignedShort();
                    }
                    case 12 -> { // CONSTANT_NameAndType
                        in.readUnsignedShort();
                        descriptorIndices.add(in.readUnsignedShort());
                    }
                    case 15 -> { // CONSTANT_MethodHandle
                        in.readUnsignedByte();
                        in.readUnsignedShort();
                    }
                    case 16 -> descriptorIndices.add(in.readUnsignedShort()); // CONSTANT_MethodType
                    case 17 -> { // CONSTANT_Dynamic
                        violations.add(name + ": unexpected CONSTANT_Dynamic pool entry");
                        in.readUnsignedShort();
                        in.readUnsignedShort();
                    }
                    case 19, 20 -> { // CONSTANT_Module, CONSTANT_Package
                        violations.add(name + ": unexpected Java 9+ module/package pool tag " + tag);
                        in.readUnsignedShort();
                    }
                    default -> throw new IOException(name + ": unsupported constant pool tag " + tag);
                }
            }

            for (int idx : classNameIndices) {
                checkClassName(name, utf8[idx], violations);
            }
            for (int idx : descriptorIndices) {
                checkDescriptorOrSignature(name, utf8[idx], violations);
            }

            int accessFlags = in.readUnsignedShort();
            boolean isInterface = (accessFlags & ACC_INTERFACE) != 0;
            in.readUnsignedShort(); // this_class
            in.readUnsignedShort(); // super_class

            int interfacesCount = in.readUnsignedShort();
            skipFully(in, interfacesCount * 2);

            int fieldsCount = in.readUnsignedShort();
            for (int i = 0; i < fieldsCount; i++) {
                in.readUnsignedShort(); // access_flags
                in.readUnsignedShort(); // name_index
                in.readUnsignedShort(); // descriptor_index
                auditAttributes(name, in, utf8, violations);
            }

            int methodsCount = in.readUnsignedShort();
            for (int i = 0; i < methodsCount; i++) {
                int methodFlags = in.readUnsignedShort();
                int methodNameIdx = in.readUnsignedShort();
                int methodDescIdx = in.readUnsignedShort();
                if (isInterface && (methodFlags & ACC_PRIVATE) != 0) {
                    violations.add(name + ": illegal private interface method "
                            + utf8[methodNameIdx] + utf8[methodDescIdx]);
                }
                auditAttributes(name, in, utf8, violations);
            }

            auditAttributes(name, in, utf8, violations);
        }
    }

    private static void auditAttributes(
            String className, DataInputStream in, String[] utf8, List<String> violations) throws IOException {
        int attrCount = in.readUnsignedShort();
        for (int i = 0; i < attrCount; i++) {
            String attrName = utf8[in.readUnsignedShort()];
            int attrLength = in.readInt();
            if (attrName != null && FORBIDDEN_ATTRIBUTES.contains(attrName)) {
                violations.add(className + ": forbidden Java 9+ attribute '" + attrName + "'");
            }
            if ("Signature".equals(attrName) && attrLength == 2) {
                checkDescriptorOrSignature(className, utf8[in.readUnsignedShort()], violations);
            } else {
                skipFully(in, attrLength);
            }
        }
    }

    private static void checkClassName(String className, String internalName, List<String> violations) {
        if (internalName == null) {
            return;
        }
        String normalized = internalName;
        while (normalized.startsWith("[")) {
            normalized = normalized.substring(1);
        }
        if (normalized.startsWith("L") && normalized.endsWith(";")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (FORBIDDEN_TYPES.contains(normalized)) {
            violations.add(className + ": forbidden class reference '" + normalized + "'");
        }
    }

    private static void checkDescriptorOrSignature(String className, String text, List<String> violations) {
        if (text == null) {
            return;
        }
        for (String forbidden : FORBIDDEN_TYPES) {
            if (text.contains("L" + forbidden + ";") || text.contains("L" + forbidden + "<")) {
                violations.add(className + ": forbidden type reference '" + forbidden + "' in " + text);
            }
        }
    }

    private static void skipFully(DataInputStream in, int length) throws IOException {
        int remaining = length;
        while (remaining > 0) {
            int skipped = in.skipBytes(remaining);
            if (skipped <= 0) {
                throw new EOFException("Unexpected EOF while skipping " + remaining + " bytes");
            }
            remaining -= skipped;
        }
    }
}
