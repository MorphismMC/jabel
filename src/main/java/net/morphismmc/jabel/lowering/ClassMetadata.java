package net.morphismmc.jabel.lowering;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.RecordComponentVisitor;

/**
 * Lightweight pre-scanned structural facts about a class file prior to running the ASM lowering chain.
 */
public final class ClassMetadata {

    public record MethodHeader(int access, String name, String descriptor) {}

    private static final int CONSTANT_UTF8 = 1;
    private static final int CONSTANT_CLASS = 7;

    private final ClassReader reader;
    private final byte[] classBytes;
    private final int version;
    private final int access;
    private final String name;
    private final String superName;
    private final Set<String> attributes;
    private final Set<String> referencedClasses;
    private final List<MethodHeader> methods;

    private ClassMetadata(
            ClassReader reader,
            byte[] classBytes,
            int version,
            int access,
            String name,
            String superName,
            Set<String> attributes,
            Set<String> referencedClasses,
            List<MethodHeader> methods) {
        this.reader = reader;
        this.classBytes = classBytes;
        this.version = version;
        this.access = access;
        this.name = name;
        this.superName = superName;
        this.attributes = attributes;
        this.referencedClasses = referencedClasses;
        this.methods = methods;
    }

    public static ClassMetadata scan(byte[] classBytes) {
        return scan(new ClassReader(classBytes), classBytes);
    }

    static ClassMetadata scan(ClassReader reader, byte[] classBytes) {
        Set<String> referencedClasses = scanClassConstants(reader, classBytes);
        Scanner scanner = new Scanner();
        reader.accept(scanner, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return scanner.build(reader, classBytes, referencedClasses);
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

    public boolean isInterface() {
        return (access & Opcodes.ACC_INTERFACE) != 0;
    }

    public boolean hasAttribute(String attributeName) {
        return attributes.contains(attributeName);
    }

    /**
     * Whether {@code internalName} appears as a {@code CONSTANT_Class} entry in the constant pool.
     */
    public boolean referencesClass(String internalName) {
        return referencedClasses.contains(internalName);
    }

    /**
     * Whether {@code internalName} appears either as a {@code CONSTANT_Class} entry or as an
     * object/signature type reference ({@code L<internalName>;} / {@code L<internalName><}) inside
     * any {@code CONSTANT_Utf8} entry (covering descriptors, generic signatures, frames, LVT entries,
     * and {@code invokedynamic}/{@code condy} arguments without disassembling method bodies).
     */
    public boolean referencesType(String internalName) {
        if (referencedClasses.contains(internalName)) {
            return true;
        }
        byte[] prefix = ("L" + internalName).getBytes(StandardCharsets.ISO_8859_1);
        int itemCount = reader.getItemCount();
        for (int i = 1; i < itemCount; i++) {
            int offset = reader.getItem(i);
            if (offset <= 0 || (classBytes[offset - 1] & 0xFF) != CONSTANT_UTF8) {
                continue;
            }
            int len = reader.readUnsignedShort(offset);
            if (len <= prefix.length) {
                continue;
            }
            int dataStart = offset + 2;
            if (containsTypeDescriptor(classBytes, dataStart, dataStart + len, prefix)) {
                return true;
            }
        }
        return false;
    }

    @Unmodifiable
    public List<MethodHeader> methods() {
        return methods;
    }

    private static Set<String> scanClassConstants(ClassReader reader, byte[] classBytes) {
        int itemCount = reader.getItemCount();
        Set<String> classes = new HashSet<>();
        char[] charBuffer = new char[reader.getMaxStringLength()];
        for (int i = 1; i < itemCount; i++) {
            int offset = reader.getItem(i);
            if (offset > 0 && (classBytes[offset - 1] & 0xFF) == CONSTANT_CLASS) {
                classes.add(reader.readUTF8(offset, charBuffer));
            }
        }
        return Collections.unmodifiableSet(classes);
    }

    private static boolean containsTypeDescriptor(byte[] bytes, int start, int end, byte[] prefix) {
        int lastStart = end - prefix.length - 1;
        for (int i = start; i <= lastStart; i++) {
            if (Arrays.equals(bytes, i, i + prefix.length, prefix, 0, prefix.length)) {
                byte next = bytes[i + prefix.length];
                if (next == ';' || next == '<') {
                    return true;
                }
            }
        }
        return false;
    }

    private static final class Scanner extends ClassVisitor {

        private int version;
        private int access;
        private @Nullable String name;
        private @Nullable String superName;
        private final Set<String> attributes = new HashSet<>();
        private final List<MethodHeader> methods = new ArrayList<>();

        @SuppressWarnings("NullAway.Init") // fields are populated by ASM visit() callbacks, not the ctor
        Scanner() {
            super(Opcodes.ASM9);
        }

        @Override
        public void visit(
                int version,
                int access,
                String name,
                String signature,
                String superName,
                String @Nullable [] interfaces) {
            this.version = version;
            this.access = access;
            this.name = name;
            this.superName = superName;
        }

        @Override
        public @Nullable RecordComponentVisitor visitRecordComponent(String name, String descriptor, String signature) {
            attributes.add("Record");
            return null;
        }

        @Override
        public void visitPermittedSubclass(String permittedSubclass) {
            attributes.add("PermittedSubclasses");
        }

        @Override
        public void visitAttribute(Attribute attribute) {
            attributes.add(attribute.type);
        }

        @Override
        public @Nullable MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String @Nullable [] exceptions) {
            methods.add(new MethodHeader(access, name, descriptor));
            return null;
        }

        ClassMetadata build(ClassReader reader, byte[] classBytes, Set<String> referencedClasses) {
            return new ClassMetadata(
                    reader,
                    classBytes,
                    version,
                    access,
                    Objects.requireNonNull(name),
                    Objects.requireNonNull(superName),
                    Collections.unmodifiableSet(attributes),
                    referencedClasses,
                    List.copyOf(methods));
        }
    }
}
