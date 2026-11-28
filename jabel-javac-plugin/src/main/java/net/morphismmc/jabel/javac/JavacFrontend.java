package net.morphismmc.jabel.javac;

import net.morphismmc.jabel.JabelConfig;
import net.morphismmc.jabel.lowering.BytecodeLoweringPipeline;
import net.morphismmc.jabel.lowering.LanguageFeature;
import net.morphismmc.jabel.lowering.LoweringContext;
import com.sun.source.util.JavacTask;

import javax.tools.JavaFileManager;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Entry point of {@code net.morphismmc.jabel.javac} that wires the thin javac frontend
 * and the bidirectional {@link InterceptingFileManager} into a {@link JavacTask}.
 */
public final class JavacFrontend {

    private JavacFrontend() {
    }

    public static void install(
            JavacTask task,
            JabelConfig config,
            List<LanguageFeature> features,
            BytecodeLoweringPipeline pipeline
    ) {
        Set<String> featuresToUnlock = new LinkedHashSet<>();
        Set<String> phantomSymbols = new LinkedHashSet<>();

        for (LanguageFeature feature : features) {
            if (config.isFeatureEnabled(feature)) {
                featuresToUnlock.addAll(feature.featureNames());
                phantomSymbols.addAll(feature.phantomSymbols());
            }
        }

        JavacInternals.FeatureUnlockLease lease = JavacInternals.unlockFeatures(featuresToUnlock);
        try {
            Object context = JavacInternals.getContext(task);
            JavaFileManager originalFm = JavacInternals.getFileManager(context);
            LoweringContext loweringContext = new LoweringContext(
                    config,
                    message -> JavacInternals.reportWarning(context, message)
            );

            if (originalFm != null) {
                JavaFileManager wrappedFm = InterceptingFileManager.wrap(originalFm, phantomSymbols, pipeline, loweringContext);
                JavacInternals.replaceFileManager(context, task, originalFm, wrappedFm);
            }

            JavacInternals.configureImplicitClassJavaBaseImports(context, featuresToUnlock);
            JavacInternals.configureTransPatternsTarget(context, featuresToUnlock);
            JavacInternals.syncCachedFeatureFlags(context, featuresToUnlock);

            task.addTaskListener(new CompilationLifecycleListener(task, phantomSymbols, loweringContext, lease));
        } catch (Throwable t) {
            lease.close();
            throw t;
        }
    }
}
