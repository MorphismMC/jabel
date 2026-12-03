package net.morphismmc.jabel.lowering;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import net.morphismmc.jabel.config.JabelConfig;
import net.morphismmc.jabel.log.JabelLogger;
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
    private final JabelLogger logger;
    private final @Nullable Function<String, @Nullable String> superclassResolver;
    private final Map<String, List<String>> sealedPermittedSubclasses = new ConcurrentHashMap<>();
    private final Map<String, String> knownSuperClasses = new ConcurrentHashMap<>();
    private final AtomicInteger classesScanned = new AtomicInteger();
    private final AtomicInteger classesLowered = new AtomicInteger();
    private final AtomicInteger classesVersionClampedOnly = new AtomicInteger();
    private final AtomicInteger classesUntouched = new AtomicInteger();

    public LoweringContext(
            JabelConfig config,
            @Nullable JabelLogger logger,
            @Nullable Function<String, @Nullable String> superclassResolver) {
        this.config = Objects.requireNonNull(config, "config");
        this.logger = logger != null ? logger : JabelLogger.noop();
        this.superclassResolver = superclassResolver;
    }

    public JabelConfig config() {
        return config;
    }

    public JabelLogger logger() {
        return logger;
    }

    public void recordClassProcessed(boolean lowered, boolean versionClamped) {
        classesScanned.incrementAndGet();
        if (lowered) {
            classesLowered.incrementAndGet();
        } else if (versionClamped) {
            classesVersionClampedOnly.incrementAndGet();
        } else {
            classesUntouched.incrementAndGet();
        }
    }

    public int classesScanned() {
        return classesScanned.get();
    }

    public int classesLowered() {
        return classesLowered.get();
    }

    public int classesVersionClampedOnly() {
        return classesVersionClampedOnly.get();
    }

    public int classesUntouched() {
        return classesUntouched.get();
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
                logger.trace("Resolved superclass for {} -> {}", internalName, normalized);
                return normalized;
            }
            knownSuperClasses.putIfAbsent(internalName, UNKNOWN_SUPER);
            logger.trace("Could not resolve superclass for {}", internalName);
        }
        return null;
    }

    public void recordSealedPermittedSubclasses(String ownerInternalName, List<String> permittedInternalNames) {
        if (!permittedInternalNames.isEmpty()) {
            List<String> copy = List.copyOf(permittedInternalNames);
            sealedPermittedSubclasses.put(ownerInternalName, copy);
            logger.trace("Recorded {} permitted subclass(es) for sealed type {}", copy.size(), ownerInternalName);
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
