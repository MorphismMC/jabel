package net.morphismmc.jabel.lowering;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.LogLevel;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/**
 * Executes enabled {@link BytecodeLowerer} ASM visitors in a single pass when a class requires lowering.
 * Visitor chaining follows the registration order of the supplied lowerer list (first = outermost).
 */
public final class LoweringPipeline {

    private final List<BytecodeLowerer> orderedLowerers;

    public LoweringPipeline(List<? extends BytecodeLowerer> lowerers) {
        this.orderedLowerers = List.copyOf(lowerers);
    }

    @SuppressWarnings("ReferenceEquality") // chain == writer detects "no visitor wrapped the writer"
    public byte[] transform(byte[] classBytes, LoweringContext context) {
        Objects.requireNonNull(classBytes, "classBytes");
        Objects.requireNonNull(context, "context");

        ClassReader reader = new ClassReader(classBytes);
        ClassMetadata metadata = ClassMetadata.scan(reader, classBytes);
        context.recordKnownClass(metadata.name(), metadata.superName());

        JabelLogger logger = context.logger();
        int origMajor = metadata.version() & 0xFFFF;
        boolean versionNeedsClamp = origMajor > (Opcodes.V1_8 & 0xFFFF);

        List<BytecodeLowerer> activeForClass = new ArrayList<>();
        boolean needsFrames = false;
        for (BytecodeLowerer lowerer : orderedLowerers) {
            if (lowerer.needsLowering(metadata, context)) {
                activeForClass.add(lowerer);
                needsFrames |= lowerer.requiresFrameComputation();
            }
        }

        if (!versionNeedsClamp && activeForClass.isEmpty()) {
            context.recordClassProcessed(false, false);
            logger.trace("Skipped {} (v{}, no lowering needed)", metadata.name(), origMajor);
            return classBytes;
        }

        ClassWriter writer =
                needsFrames ? new HierarchyAwareClassWriter(ClassWriter.COMPUTE_FRAMES, context) : new ClassWriter(0);

        boolean debugEnabled = logger.isEnabled(LogLevel.DEBUG);
        List<String> appliedNames = debugEnabled ? new ArrayList<>(activeForClass.size()) : List.of();
        boolean anyLowererApplied = false;
        ClassVisitor chain = versionNeedsClamp ? new ClassVersionClampVisitor(Opcodes.V1_8, writer) : writer;
        for (int i = activeForClass.size() - 1; i >= 0; i--) {
            BytecodeLowerer lowerer = activeForClass.get(i);
            ClassVisitor next = lowerer.createVisitor(chain, metadata, context);
            if (next != null) {
                chain = next;
                anyLowererApplied = true;
                if (debugEnabled) {
                    appliedNames.add(lowerer.name());
                }
            }
        }

        if (chain == writer) {
            // Every active lowerer produced a no-op visitor (e.g. a warning-only check) and the
            // version needs no clamp — return the input as-is instead of paying for a full rewrite.
            context.recordClassProcessed(false, false);
            logger.trace("Skipped rewrite of {} (v{}, lowerers returned no-op)", metadata.name(), origMajor);
            return classBytes;
        }

        reader.accept(chain, needsFrames ? ClassReader.EXPAND_FRAMES : 0);
        byte[] lowered = writer.toByteArray();
        context.recordClassProcessed(anyLowererApplied, versionNeedsClamp);
        if (debugEnabled) {
            int targetMajor = versionNeedsClamp ? (Opcodes.V1_8 & 0xFFFF) : origMajor;
            logger.debug(
                    "Lowered {} (v{} -> v{}, lowerers=[{}], frames={}, {} -> {} bytes)",
                    metadata.name(),
                    origMajor,
                    targetMajor,
                    String.join(", ", appliedNames),
                    needsFrames,
                    classBytes.length,
                    lowered.length);
        }
        return lowered;
    }

    private static final class ClassVersionClampVisitor extends ClassVisitor {
        private final int maxVersion;

        ClassVersionClampVisitor(int maxVersion, ClassVisitor delegate) {
            super(Opcodes.ASM9, delegate);
            this.maxVersion = maxVersion;
        }

        @Override
        public void visit(
                int version, int access, String name, String signature, String superName, String[] interfaces) {
            int clamped = (version & 0xFFFF) > (maxVersion & 0xFFFF) ? maxVersion : version;
            super.visit(clamped, access, name, signature, superName, interfaces);
        }
    }
}
