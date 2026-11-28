package net.morphismmc.jabel.feature;

import net.morphismmc.jabel.JabelConfig;
import net.morphismmc.jabel.lowering.ClassMetadata;
import net.morphismmc.jabel.lowering.LanguageFeature;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.objectweb.asm.Attribute;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.RecordComponentVisitor;

import java.util.Set;

/**
 * Lowers Java 17 {@code sealed} classes by stripping the {@code PermittedSubclasses} attribute by default
 * (for strict Java 8 classfiles), or preserving/completing it when {@code keep-sealed-metadata} is enabled.
 */
public final class SealedFeature implements LanguageFeature {

    private static final Set<String> FEATURES = Set.of(
            "SEALED_CLASSES",
            "PRIVATE_MEMBERS_IN_PERMITS_CLAUSE"
    );

    @Override
    public String id() {
        return "sealed";
    }

    @Override
    public int introducedIn() {
        return 17;
    }

    @Override
    public int order() {
        return 300;
    }

    @Override
    public Set<String> featureNames() {
        return FEATURES;
    }

    @Override
    public boolean needsTransformation(ClassMetadata metadata, JabelConfig config) {
        if (!config.keepSealedMetadata()) {
            return metadata.hasPermittedSubclassesAttribute();
        }
        return contextHasPermitted(metadata);
    }

    private static boolean contextHasPermitted(ClassMetadata metadata) {
        // When keep-sealed-metadata is requested, always allow visitor to check LoweringContext if needed.
        return metadata.hasPermittedSubclassesAttribute()
                || (metadata.access() & (Opcodes.ACC_FINAL | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT)) != Opcodes.ACC_FINAL;
    }

    @Override
    public ClassVisitor createVisitor(ClassVisitor delegate, ClassMetadata metadata, LoweringContext context) {
        boolean keepMetadata = context.config().keepSealedMetadata();
        if (!keepMetadata) {
            return new ClassVisitor(Opcodes.ASM9, delegate) {
                @Override
                public void visitPermittedSubclass(String permittedSubclass) {
                    // Strip PermittedSubclasses attribute in strict Java 8 mode
                }

                @Override
                public void visitAttribute(Attribute attribute) {
                    if (!"PermittedSubclasses".equals(attribute.type)) {
                        super.visitAttribute(attribute);
                    }
                }
            };
        }

        // keep-sealed-metadata=true: javac may omit PermittedSubclasses when target is JDK 8, so synthesize it from context
        var fromContext = context.sealedPermittedSubclasses().get(metadata.name());
        if (fromContext == null || fromContext.isEmpty()) {
            return delegate;
        }
        return new ClassVisitor(Opcodes.ASM9, delegate) {
            private final java.util.Set<String> emitted = new java.util.LinkedHashSet<>();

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
        };
    }
}
