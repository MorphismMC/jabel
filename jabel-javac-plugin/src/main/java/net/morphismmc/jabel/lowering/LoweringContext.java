package net.morphismmc.jabel.lowering;

import net.morphismmc.jabel.JabelConfig;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Shared compilation context passed to ASM lowering visitors.
 */
public final class LoweringContext {

    private final JabelConfig config;
    private final Consumer<String> warningReporter;
    private final Map<String, List<String>> sealedPermittedSubclasses = new ConcurrentHashMap<>();
    private final Map<String, String> knownSuperClasses = new ConcurrentHashMap<>();

    public LoweringContext(JabelConfig config) {
        this(config, null);
    }

    public LoweringContext(JabelConfig config, Consumer<String> warningReporter) {
        this.config = Objects.requireNonNull(config, "config");
        this.warningReporter = warningReporter != null ? warningReporter : msg -> {
        };
    }

    public JabelConfig config() {
        return config;
    }

    public void reportWarning(String message) {
        if (message != null && !message.isEmpty()) {
            warningReporter.accept(message);
        }
    }

    public Map<String, List<String>> sealedPermittedSubclasses() {
        return sealedPermittedSubclasses;
    }

    public Map<String, String> knownSuperClasses() {
        return knownSuperClasses;
    }

    public void recordKnownClass(String internalName, String superInternalName) {
        if (internalName != null && superInternalName != null) {
            knownSuperClasses.put(internalName, superInternalName);
        }
    }

    public void recordSealedPermittedSubclasses(String ownerInternalName, List<String> permittedInternalNames) {
        if (ownerInternalName != null && permittedInternalNames != null && !permittedInternalNames.isEmpty()) {
            sealedPermittedSubclasses.put(ownerInternalName, List.copyOf(permittedInternalNames));
        }
    }
}
