package net.morphismmc.jabel.javac;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.morphismmc.jabel.log.JabelLogger;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Produces sanitized platform class stubs from the host compiling JDK for Phantom Symbols
 * that do not exist in {@code --release 8}'s {@code ct.sym}.
 *
 * <p>Stripping {@code private} members and method bodies avoids pulling in JDK 24/25 internal
 * implementation classes (such as {@code java.lang.classfile.*}) referenced by private helpers
 * inside {@code SwitchBootstraps}.
 */
final class PhantomStubGenerator {

    private static final byte[] ABSENT = new byte[0];
    private static final Map<String, byte[]> CACHE = new ConcurrentHashMap<>();

    private PhantomStubGenerator() {}

    static byte @Nullable [] findSanitizedStub(String binaryName, JabelLogger logger) {
        byte[] cached = CACHE.computeIfAbsent(binaryName, name -> generateStubOrAbsent(name, logger));
        return cached.length == 0 ? null : cached;
    }

    private static byte[] generateStubOrAbsent(String binaryName, JabelLogger logger) {
        String resourcePath = "/" + binaryName.replace('.', '/') + ".class";
        byte[] raw;
        try (InputStream in = Object.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                logger.trace("Phantom platform class absent on host JDK: {}", binaryName);
                return ABSENT;
            }
            raw = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read phantom platform class: " + binaryName, e);
        }

        ClassReader reader = new ClassReader(raw);
        ClassWriter writer = new ClassWriter(0);
        String internalSelf = binaryName.replace('.', '/');
        ClassVisitor sanitizer = new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public void visit(
                    int version, int access, String name, String signature, String superName, String[] interfaces) {
                // Keep signature/flags intact, clamp version to V1_8 so javac's ClassReader never complains
                super.visit(Opcodes.V1_8, access, name, signature, superName, interfaces);
            }

            @Override
            public void visitInnerClass(String name, String outerName, String innerName, int access) {
                // Keep only non-private inner-class metadata belonging to this class itself;
                // stripping foreign/private entries (like EnumDesc / ResolvedEnumLabel inside SwitchBootstraps)
                // prevents premature ClassReader.readInnerClasses side effects across compilation orderings.
                if ((access & Opcodes.ACC_PRIVATE) == 0
                        && (internalSelf.equals(name) || internalSelf.equals(outerName))) {
                    super.visitInnerClass(name, outerName, innerName, access);
                }
            }

            @Override
            public void visitNestHost(String nestHost) {
                // Strip nest metadata so ClassFinder does not resolve unrelated outer/inner classes
            }

            @Override
            public void visitNestMember(String nestMember) {}

            @Override
            public void visitPermittedSubclass(String permittedSubclass) {}

            @Override
            public void visitAttribute(Attribute attribute) {
                if ("NestHost".equals(attribute.type)
                        || "NestMembers".equals(attribute.type)
                        || "PermittedSubclasses".equals(attribute.type)) {
                    return;
                }
                super.visitAttribute(attribute);
            }

            @Override
            public @Nullable FieldVisitor visitField(
                    int access, String name, String descriptor, String signature, Object value) {
                if ((access & Opcodes.ACC_PRIVATE) != 0) {
                    return null;
                }
                return super.visitField(access, name, descriptor, signature, value);
            }

            @Override
            public @Nullable MethodVisitor visitMethod(
                    int access, String name, String descriptor, String signature, String[] exceptions) {
                if ((access & Opcodes.ACC_PRIVATE) != 0 || "<clinit>".equals(name)) {
                    return null;
                }
                return super.visitMethod(access, name, descriptor, signature, exceptions);
            }
        };
        reader.accept(sanitizer, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        byte[] stub = writer.toByteArray();
        logger.trace("Generated sanitized phantom stub for {} ({} -> {} bytes)", binaryName, raw.length, stub.length);
        return stub;
    }
}
