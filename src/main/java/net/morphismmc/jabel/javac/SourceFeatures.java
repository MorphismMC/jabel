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
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.LogLevel;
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

        default int acquiredCount() {
            return 0;
        }
    }

    @CheckReturnValue // dropping the lease leaks the patched minLevel across the compiler ClassLoader
    static Lease unlock(Map<String, FeatureHandle> features, Set<String> featureNames) {
        return unlock(features, featureNames, JabelLogger.noop());
    }

    @CheckReturnValue // dropping the lease leaks the patched minLevel across the compiler ClassLoader
    static Lease unlock(Map<String, FeatureHandle> features, Set<String> featureNames, JabelLogger logger) {
        if (featureNames.isEmpty()) {
            return () -> {};
        }
        Set<String> effectiveFeatures = new LinkedHashSet<>(featureNames);
        IMPLIED_FEATURES.forEach((implying, implied) -> {
            if (effectiveFeatures.contains(implying) && features.containsKey(implying)) {
                effectiveFeatures.add(implied);
            }
        });

        boolean debugEnabled = logger.isEnabled(LogLevel.DEBUG);
        List<FeatureHandle> acquired = new ArrayList<>();
        List<String> acquiredNames = debugEnabled ? new ArrayList<>(effectiveFeatures.size()) : List.of();
        List<String> skippedNames = debugEnabled ? new ArrayList<>() : List.of();
        int newlyPatchedCount = 0;

        synchronized (ACTIVE) {
            for (String name : effectiveFeatures) {
                FeatureHandle feature = features.get(name);
                if (feature == null) {
                    if (debugEnabled) {
                        skippedNames.add(name);
                    }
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
                    newlyPatchedCount++;
                }
                entry.refCount++;
                acquired.add(feature);
                if (debugEnabled) {
                    acquiredNames.add(name);
                }
            }
        }
        if (debugEnabled) {
            logger.debug(
                    "Unlocked {} javac Source.Feature(s): [{}]", acquired.size(), String.join(", ", acquiredNames));
            if (!skippedNames.isEmpty()) {
                logger.debug(
                        "Skipped {} feature(s) unavailable on host javac: [{}]",
                        skippedNames.size(),
                        String.join(", ", skippedNames));
            }
        }
        logger.trace(
                "Acquired SourceFeatures.Lease ({} handle(s), {} newly patched)", acquired.size(), newlyPatchedCount);
        return acquired.isEmpty() ? () -> {} : new ActiveLease(acquired, logger);
    }

    @SuppressWarnings("EmptyCatch") // lease restore is best-effort
    private static void release(Collection<FeatureHandle> handles, JabelLogger logger) {
        int restoredCount = 0;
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
                    restoredCount++;
                }
            }
        }
        logger.trace("Released SourceFeatures.Lease ({} handle(s), {} restored)", handles.size(), restoredCount);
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
        private final JabelLogger logger;
        private final AtomicBoolean closed = new AtomicBoolean();

        ActiveLease(List<FeatureHandle> acquired, JabelLogger logger) {
            this.acquired = acquired;
            this.logger = logger;
        }

        @Override
        public int acquiredCount() {
            return acquired.size();
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                release(acquired, logger);
            }
        }
    }
}
