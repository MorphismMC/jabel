package net.morphismmc.jabel.javac;

import com.sun.source.util.JavacTask;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import net.morphismmc.jabel.JabelConfig;
import net.morphismmc.jabel.lowering.BytecodeLoweringPipeline;
import net.morphismmc.jabel.lowering.LanguageFeature;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;

/**
 * Entry point of {@code net.morphismmc.jabel.javac} that wires the thin javac frontend
 * and the bidirectional {@link InterceptingFileManager} into a {@link JavacTask}.
 */
public final class JavacFrontend {

    private static final List<JavaFileManager.Location> SUPERCLASS_LOOKUP_LOCATIONS = List.of(
            StandardLocation.CLASS_OUTPUT,
            StandardLocation.CLASS_PATH,
            StandardLocation.PLATFORM_CLASS_PATH,
            StandardLocation.SYSTEM_MODULES);

    private JavacFrontend() {}

    public static void install(JavacTask task, JabelConfig config, List<LanguageFeature> features) {
        Object context = JavacInternals.getContext(task);
        if (!JavacInternals.isJava8Target(context)) {
            JavacInternals.reportWarning(
                    context,
                    "Jabel is inactive for this compilation: it only lowers bytecode when targeting Java 8"
                            + " (--release 8)");
            return;
        }

        Set<String> featuresToUnlock = new LinkedHashSet<>();
        Set<String> phantomSymbols = new LinkedHashSet<>();

        for (LanguageFeature feature : features) {
            featuresToUnlock.addAll(feature.featureNames());
            phantomSymbols.addAll(feature.phantomSymbols());
        }

        JavacInternals.FeatureUnlockLease lease = JavacInternals.unlockFeatures(featuresToUnlock);
        try {
            BytecodeLoweringPipeline pipeline = new BytecodeLoweringPipeline(features);
            JavaFileManager originalFm = JavacInternals.getFileManager(context);
            LoweringContext loweringContext = new LoweringContext(
                    config,
                    message -> JavacInternals.reportWarning(context, message),
                    internalName -> resolveSuperName(originalFm, internalName));

            JavaFileManager wrappedFm =
                    InterceptingFileManager.wrap(originalFm, phantomSymbols, pipeline, loweringContext);
            JavacInternals.replaceFileManager(context, task, originalFm, wrappedFm);

            JavacInternals.configureImplicitClassJavaBaseImports(context, featuresToUnlock);
            JavacInternals.configureTransPatternsTarget(context, featuresToUnlock);
            JavacInternals.syncCachedFeatureFlags(context, featuresToUnlock);

            task.addTaskListener(
                    new CompilationLifecycleListener(task, phantomSymbols, loweringContext, originalFm, lease));
        } catch (Throwable t) {
            lease.close();
            throw t;
        }
    }

    /**
     * Reads the direct superclass of a binary class from the compilation file manager —
     * covers classes compiled in a previous round, external {@code -classpath} jars, and
     * platform/ct.sym classes invisible to the compiler JVM's classloaders.
     */
    private static @Nullable String resolveSuperName(JavaFileManager fm, String internalName) {
        String binaryName = internalName.replace('/', '.');
        for (JavaFileManager.Location location : SUPERCLASS_LOOKUP_LOCATIONS) {
            try {
                JavaFileObject jfo = fm.getJavaFileForInput(location, binaryName, JavaFileObject.Kind.CLASS);
                if (jfo == null) {
                    continue;
                }
                try (InputStream in = jfo.openInputStream()) {
                    String superName = new ClassReader(in).getSuperName();
                    return "java/lang/Record".equals(superName) ? "java/lang/Object" : superName;
                }
            } catch (IOException | RuntimeException | LinkageError e) {
                // Location unsupported by this file manager or class not present — try next.
            }
        }
        return null;
    }
}
