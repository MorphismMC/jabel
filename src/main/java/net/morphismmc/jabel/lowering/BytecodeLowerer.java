package net.morphismmc.jabel.lowering;

import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassVisitor;

/**
 * Pure ASM bytecode lowering step executed by {@link LoweringPipeline}.
 */
public interface BytecodeLowerer {

    /**
     * Human-readable name for diagnostics and logging.
     */
    @Contract(pure = true)
    default String name() {
        return getClass().getSimpleName();
    }

    /**
     * Fast predicate indicating whether the scanned class may require bytecode lowering.
     */
    @Contract(pure = true)
    boolean needsLowering(ClassMetadata metadata, LoweringContext context);

    /**
     * Whether this lowerer modifies control flow or types in ways that require stack-map frame
     * recomputation ({@code COMPUTE_FRAMES} + {@code EXPAND_FRAMES}).
     */
    @Contract(pure = true)
    default boolean requiresFrameComputation() {
        return false;
    }

    /**
     * Creates an ASM {@link ClassVisitor} for bytecode lowering, or {@code null} if this class
     * requires no transformation after consulting {@code context}.
     */
    @Nullable
    ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context);
}
