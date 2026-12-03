package net.morphismmc.jabel.javac;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TaskEvent;
import com.sun.source.util.TaskListener;
import com.sun.source.util.Trees;
import java.util.HashSet;
import java.util.Set;
import javax.lang.model.util.Elements;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.log.LogLevel;
import net.morphismmc.jabel.lowering.LoweringContext;

/**
 * Coordinates per-compilation lifecycle:
 * <ul>
 *   <li>Runs {@link PhantomSymbolGuard} after {@code ANALYZE}</li>
 *   <li>Records class hierarchy &amp; sealed permitted subclass metadata into {@link LoweringContext}</li>
 *   <li>Releases {@link SourceFeatures.Lease} when {@code COMPILATION} finishes</li>
 * </ul>
 */
final class CompilationTaskListener implements TaskListener {

    private final Trees trees;
    private final Elements elements;
    private final Set<String> phantomBinaryNames;
    private final Set<String> phantomCanonicalPrefixes;
    private final Set<String> phantomOnlyPackages;
    private final LoweringContext loweringContext;
    private final SourceFeatures.Lease featureLease;
    private final long startNanos;

    CompilationTaskListener(
            JavacTask task,
            Set<String> phantomBinaryNames,
            Set<String> phantomOnlyPackages,
            LoweringContext loweringContext,
            SourceFeatures.Lease featureLease,
            long startNanos) {
        this.trees = Trees.instance(task);
        this.elements = task.getElements();
        this.phantomBinaryNames = phantomBinaryNames;
        this.phantomCanonicalPrefixes = buildCanonicalPrefixes(phantomBinaryNames);
        this.phantomOnlyPackages = phantomOnlyPackages;
        this.loweringContext = loweringContext;
        this.featureLease = featureLease;
        this.startNanos = startNanos;
    }

    private static Set<String> buildCanonicalPrefixes(Set<String> phantomBinaryNames) {
        if (phantomBinaryNames.isEmpty()) {
            return Set.of();
        }
        Set<String> prefixes = new HashSet<>(phantomBinaryNames.size() * 2);
        for (String binary : phantomBinaryNames) {
            prefixes.add(binary);
            prefixes.add(binary.replace('$', '.'));
        }
        return Set.copyOf(prefixes);
    }

    @Override
    public void finished(TaskEvent e) {
        switch (e.getKind()) {
            case ANALYZE -> {
                CompilationUnitTree cu = e.getCompilationUnit();
                if (cu != null) {
                    JabelLogger logger = loweringContext.logger();
                    if (logger.isEnabled(LogLevel.TRACE)) {
                        logger.trace(
                                "Analyzing compilation unit: {}",
                                cu.getSourceFile().getName());
                    }
                    new PhantomSymbolGuard(
                                    trees,
                                    elements,
                                    cu,
                                    phantomBinaryNames,
                                    phantomCanonicalPrefixes,
                                    phantomOnlyPackages,
                                    loweringContext)
                            .scan(cu, null);
                }
            }
            case COMPILATION -> {
                try {
                    featureLease.close();
                } finally {
                    JabelLogger logger = loweringContext.logger();
                    if (logger.isEnabled(LogLevel.INFO)) {
                        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
                        logger.info(
                                "Finished compilation in {}ms (classes: {} total, {} lowered, {} version-clamped, {}"
                                        + " untouched)",
                                elapsedMs,
                                loweringContext.classesScanned(),
                                loweringContext.classesLowered(),
                                loweringContext.classesVersionClampedOnly(),
                                loweringContext.classesUntouched());
                    }
                }
            }
            default -> {}
        }
    }
}
