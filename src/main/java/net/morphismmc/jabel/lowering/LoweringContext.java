package net.morphismmc.jabel.lowering;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.morphismmc.jabel.JabelConfig;
import org.jspecify.annotations.Nullable;

/**
 * Shared compilation context passed to ASM lowering visitors.
 */
public final class LoweringContext {

    private final JabelConfig config;
    private final Consumer<String> warningReporter;
    private final @Nullable Function<String, @Nullable String> superclassResolver;
    private final Map<String, List<String>> sealedPermittedSubclasses = new ConcurrentHashMap<>();
    private final Map<String, String> knownSuperClasses = new ConcurrentHashMap<>();

    public LoweringContext(JabelConfig config) {
        this(config, null, null);
    }

    public LoweringContext(JabelConfig config, @Nullable Consumer<String> warningReporter) {
        this(config, warningReporter, null);
    }

    public LoweringContext(
            JabelConfig config,
            @Nullable Consumer<String> warningReporter,
            @Nullable Function<String, @Nullable String> superclassResolver) {
        this.config = Objects.requireNonNull(config, "config");
        this.warningReporter = warningReporter != null ? warningReporter : msg -> {};
        this.superclassResolver = superclassResolver;
    }

    public JabelConfig config() {
        return config;
    }

    public void reportWarning(String message) {
        if (!message.isEmpty()) {
            warningReporter.accept(message);
        }
    }

    /**
     * Optional fallback for resolving a class's direct superclass internal name when the class
     * is not part of the current compilation round (classpath jars, previously compiled output,
     * platform classes). Returns {@code null} when the class cannot be resolved.
     */
    public @Nullable Function<String, @Nullable String> superclassResolver() {
        return superclassResolver;
    }

    public Map<String, List<String>> sealedPermittedSubclasses() {
        return sealedPermittedSubclasses;
    }

    public Map<String, String> knownSuperClasses() {
        return knownSuperClasses;
    }

    public void recordKnownClass(String internalName, String superInternalName) {
        knownSuperClasses.put(internalName, superInternalName);
    }

    public void recordSealedPermittedSubclasses(String ownerInternalName, List<String> permittedInternalNames) {
        if (!permittedInternalNames.isEmpty()) {
            sealedPermittedSubclasses.put(ownerInternalName, List.copyOf(permittedInternalNames));
        }
    }
}
