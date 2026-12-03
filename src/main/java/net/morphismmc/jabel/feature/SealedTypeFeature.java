package net.morphismmc.jabel.feature;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.morphismmc.jabel.lowering.BytecodeLowerer;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Lowers Java 17 {@code sealed} types by stripping the {@code PermittedSubclasses} attribute by default
 * (for strict Java 8 classfiles), or preserving/completing it when {@code keep-sealed-metadata} is enabled.
 */
final class SealedTypeFeature implements LanguageFeature, BytecodeLowerer {

    private static final String PERMITTED_SUBCLASSES = "PermittedSubclasses";
    private static final Set<String> FEATURES = Set.of("SEALED_CLASSES", "PRIVATE_MEMBERS_IN_PERMITS_CLAUSE");

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }

    @Override
    public BytecodeLowerer lowerer() {
        return this;
    }

    @Override
    public boolean needsLowering(ClassMetadata metadata, LoweringContext context) {
        if (!context.config().keepSealedMetadata()) {
            return metadata.hasAttribute(PERMITTED_SUBCLASSES);
        }
        return !context.permittedSubclassesOf(metadata.name()).isEmpty();
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        if (!context.config().keepSealedMetadata()) {
            context.logger().trace("SealedTypeFeature: stripping PermittedSubclasses from {}", metadata.name());
            return new StripPermittedSubclassesVisitor(delegate);
        }
        // keep-sealed-metadata=true: javac may omit PermittedSubclasses when target is JDK 8, so synthesize it from
        // context
        List<String> permitted = context.permittedSubclassesOf(metadata.name());
        context.logger()
                .trace(
                        "SealedTypeFeature: preserving {} permitted subclass(es) on {}",
                        permitted.size(),
                        metadata.name());
        return new PreservePermittedSubclassesVisitor(delegate, permitted);
    }

    private static final class StripPermittedSubclassesVisitor extends ClassVisitor {

        StripPermittedSubclassesVisitor(ClassVisitor delegate) {
            super(Opcodes.ASM9, delegate);
        }

        @Override
        public void visitPermittedSubclass(String permittedSubclass) {
            // Strip PermittedSubclasses attribute in strict Java 8 mode
        }

        @Override
        public void visitAttribute(Attribute attribute) {
            if (!PERMITTED_SUBCLASSES.equals(attribute.type)) {
                super.visitAttribute(attribute);
            }
        }
    }

    private static final class PreservePermittedSubclassesVisitor extends ClassVisitor {

        private final List<String> fromContext;
        private final Set<String> emitted = new LinkedHashSet<>();

        PreservePermittedSubclassesVisitor(ClassVisitor delegate, List<String> fromContext) {
            super(Opcodes.ASM9, delegate);
            this.fromContext = fromContext;
        }

        @Override
        public void visitPermittedSubclass(String permittedSubclass) {
            emitted.add(permittedSubclass);
            super.visitPermittedSubclass(permittedSubclass);
        }

        @Override
        public void visitEnd() {
            for (String sub : fromContext) {
                if (emitted.add(sub)) {
                    super.visitPermittedSubclass(sub);
                }
            }
            super.visitEnd();
        }
    }
}
