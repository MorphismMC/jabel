package net.morphismmc.jabel.javac;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.morphismmc.jabel.javac.JavacInternals.FeatureHandle;
import org.jetbrains.annotations.CheckReturnValue;

/**
 * Patches {@code Source.Feature.minLevel} behind reference-counted {@link Lease}
 * scopes isolated per compiler {@link ClassLoader} (via {@link FeatureHandle} identity), restoring
 * both {@code minLevel} and javac's {@code Preview$1} switch-map slot when the last lease closes.
 */
final class SourceFeatures {

    /** Features javac keeps disabled on JDK 8 — unlock them to {@code JDK9} instead of {@code JDK8}. */
    static final Set<String> FEATURES_DISABLED_ON_JDK8 = Set.of("DEPRECATION_ON_IMPORT", "UNDERSCORE_IDENTIFIER");

    /** Extra features unlocked when the implying feature was requested and exists on the host javac. */
    private static final Map<String, String> IMPLIED_FEATURES = Map.of("UNNAMED_VARIABLES", "UNDERSCORE_IDENTIFIER");

    /**
     * Keyed weakly by {@link FeatureHandle} (strongly held by {@link JavacInternals} for the
     * lifetime of its compiler {@link ClassLoader}); {@link Entry} holds no back-reference so
     * isolated compiler classloaders remain eligible for GC.
     */
    private static final Map<FeatureHandle, Entry> ACTIVE = new WeakHashMap<>();

    private SourceFeatures() {}

    interface Lease extends AutoCloseable {
        @Override
        void close();
    }

    @CheckReturnValue // dropping the lease leaks the patched minLevel across the compiler ClassLoader
    static Lease unlock(Map<String, FeatureHandle> features, Set<String> featureNames) {
        if (featureNames.isEmpty()) {
            return () -> {};
        }
        Set<String> effectiveFeatures = new LinkedHashSet<>(featureNames);
        IMPLIED_FEATURES.forEach((implying, implied) -> {
            if (effectiveFeatures.contains(implying) && features.containsKey(implying)) {
                effectiveFeatures.add(implied);
            }
        });

        List<FeatureHandle> acquired = new ArrayList<>();
        synchronized (ACTIVE) {
            for (String name : effectiveFeatures) {
                FeatureHandle feature = features.get(name);
                if (feature == null) {
                    continue; // Feature introduced in a newer JDK than the running compiler
                }
                Entry entry = ACTIVE.get(feature);
                if (entry == null) {
                    int originalPreviewCase = feature.previewSwitchCase();
                    entry = new Entry(feature.minLevel(), originalPreviewCase);
                    ACTIVE.put(feature, entry);
                    feature.setMinLevel(FEATURES_DISABLED_ON_JDK8.contains(name) ? "JDK9" : "JDK8");
                    if (originalPreviewCase != 0) {
                        feature.setPreviewSwitchCase(0);
                    }
                }
                entry.refCount++;
                acquired.add(feature);
            }
        }
        return acquired.isEmpty() ? () -> {} : new ActiveLease(acquired);
    }

    @SuppressWarnings("EmptyCatch") // lease restore is best-effort
    private static void release(Collection<FeatureHandle> handles) {
        synchronized (ACTIVE) {
            for (FeatureHandle feature : handles) {
                Entry entry = ACTIVE.get(feature);
                if (entry == null) {
                    continue;
                }
                entry.refCount--;
                if (entry.refCount <= 0) {
                    ACTIVE.remove(feature);
                    try {
                        feature.setMinLevel(entry.originalMinLevel);
                    } catch (RuntimeException ignored) {
                    }
                    if (entry.originalPreviewCase != 0) {
                        feature.setPreviewSwitchCase(entry.originalPreviewCase);
                    }
                }
            }
        }
    }

    private static final class Entry {
        final String originalMinLevel;
        final int originalPreviewCase;
        int refCount;

        Entry(String originalMinLevel, int originalPreviewCase) {
            this.originalMinLevel = originalMinLevel;
            this.originalPreviewCase = originalPreviewCase;
        }
    }

    private static final class ActiveLease implements Lease {
        private final List<FeatureHandle> acquired;
        private final AtomicBoolean closed = new AtomicBoolean();

        ActiveLease(List<FeatureHandle> acquired) {
            this.acquired = acquired;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                release(acquired);
            }
        }
    }
}
