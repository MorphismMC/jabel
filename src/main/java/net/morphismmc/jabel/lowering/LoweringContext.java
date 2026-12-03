package net.morphismmc.jabel.lowering;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.morphismmc.jabel.config.JabelConfig;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.Nullable;

/**
 * Shared compilation context passed to ASM lowering visitors.
 */
public final class LoweringContext {

    private static final String RECORD_INTERNAL = "java/lang/Record";
    private static final String OBJECT_INTERNAL = "java/lang/Object";
    private static final String UNKNOWN_SUPER = "";

    private final JabelConfig config;
    private final Consumer<String> warningReporter;
    private final @Nullable Function<String, @Nullable String> superclassResolver;
    private final Map<String, List<String>> sealedPermittedSubclasses = new ConcurrentHashMap<>();
    private final Map<String, String> knownSuperClasses = new ConcurrentHashMap<>();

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

    public void recordKnownClass(String internalName, String superInternalName) {
        knownSuperClasses.put(internalName, normalizeSuperName(superInternalName));
    }

    /**
     * Resolves the direct superclass internal name of {@code internalName} from recorded user
     * hierarchy or the configured fallback resolver, caching resolved entries for subsequent lookups.
     */
    public @Nullable String resolveSuperClass(String internalName) {
        if (OBJECT_INTERNAL.equals(internalName)) {
            return null;
        }
        String known = knownSuperClasses.get(internalName);
        if (known != null) {
            return UNKNOWN_SUPER.equals(known) ? null : known;
        }
        if (superclassResolver != null) {
            String resolved = superclassResolver.apply(internalName);
            if (resolved != null) {
                String normalized = normalizeSuperName(resolved);
                knownSuperClasses.put(internalName, normalized);
                return normalized;
            }
            knownSuperClasses.putIfAbsent(internalName, UNKNOWN_SUPER);
        }
        return null;
    }

    public void recordSealedPermittedSubclasses(String ownerInternalName, List<String> permittedInternalNames) {
        if (!permittedInternalNames.isEmpty()) {
            sealedPermittedSubclasses.put(ownerInternalName, List.copyOf(permittedInternalNames));
        }
    }

    @Unmodifiable
    public List<String> permittedSubclassesOf(String ownerInternalName) {
        return sealedPermittedSubclasses.getOrDefault(ownerInternalName, List.of());
    }

    private static String normalizeSuperName(String superInternalName) {
        return RECORD_INTERNAL.equals(superInternalName) ? OBJECT_INTERNAL : superInternalName;
    }
}
