package net.morphismmc.jabel.javac;

import com.sun.source.util.JavacTask;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.StandardLocation;
import net.morphismmc.jabel.config.JabelConfig;
import net.morphismmc.jabel.log.JabelLogger;
import net.morphismmc.jabel.lowering.LoweringContext;
import net.morphismmc.jabel.lowering.LoweringPipeline;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;

/**
 * Entry point of {@code net.morphismmc.jabel.javac} that wires the thin javac frontend
 * and the bidirectional {@link JabelFileManager} into a {@link JavacTask}.
 */
public final class JavacFrontend {

    private static final List<JavaFileManager.Location> CLASS_LOOKUP_LOCATIONS = List.of(
            StandardLocation.CLASS_OUTPUT,
            StandardLocation.CLASS_PATH,
            StandardLocation.PLATFORM_CLASS_PATH,
            StandardLocation.SYSTEM_MODULES);

    private static final Set<JavaFileObject.Kind> PACKAGE_CONTENT_KINDS =
            EnumSet.of(JavaFileObject.Kind.CLASS, JavaFileObject.Kind.SOURCE, JavaFileObject.Kind.OTHER);

    private JavacFrontend() {}

    public static void install(
            JavacTask task,
            JabelConfig config,
            Set<String> featuresToUnlock,
            Set<String> phantomSymbols,
            LoweringPipeline pipeline) {
        long startNanos = System.nanoTime();
        JavacInternals javac = JavacInternals.of(task);
        JabelLogger logger = new JabelLogger(config.logLevel(), javac.createLogSink());
        String target = javac.targetName();
        // Unknown javac layout (null target) preserves the historical behavior of always installing.
        // Jabel must not attach to compilations for newer targets: its CLASS_OUTPUT interception
        // would clamp the classfile version to v52 while leaving Java 9+ bootstrap methods intact.
        if (target != null && !"JDK1_8".equals(target)) {
            logger.warn("Jabel is inactive for this compilation: it only lowers bytecode when targeting Java 8"
                    + " (--release 8)");
            logger.debug("Skipping Jabel installation for target {}", target);
            return;
        }

        Set<String> unlocked = Set.copyOf(featuresToUnlock);
        Set<String> phantoms = Set.copyOf(phantomSymbols);
        SourceFeatures.Lease lease = SourceFeatures.unlock(javac.features(), unlocked, logger);
        try {
            JavaFileManager originalFm = javac.fileManager();
            Set<String> phantomOnlyPackages = findPhantomOnlyPackages(originalFm, phantoms);
            LoweringContext loweringContext = new LoweringContext(
                    config, logger, internalName -> resolveSuperName(originalFm, internalName, logger));

            JavaFileManager wrappedFm = JabelFileManager.wrap(originalFm, phantoms, pipeline, loweringContext);
            javac.replaceFileManager(originalFm, wrappedFm);

            JavacFeaturePatches.apply(javac, unlocked, phantomOnlyPackages, logger);

            Set<String> openedModules = JavacInternals.openedModules();
            if (!openedModules.isEmpty()) {
                logger.debug("Opened compiler module(s) via Reflect fallback: {}", openedModules);
            }
            if (!phantomOnlyPackages.isEmpty()) {
                logger.debug(
                        "Detected {} phantom-only package(s): {}", phantomOnlyPackages.size(), phantomOnlyPackages);
            }

            task.addTaskListener(new CompilationTaskListener(
                    task, phantoms, phantomOnlyPackages, loweringContext, lease, startNanos));
            logger.info(
                    "Initialized (target={}, log={}, keepSealedMetadata={}, features={}, phantoms={})",
                    target != null ? target : "unknown",
                    config.logLevel(),
                    config.keepSealedMetadata(),
                    lease.acquiredCount(),
                    phantoms.size());
        } catch (Throwable t) {
            lease.close();
            throw t;
        }
    }

    private static Set<String> findPhantomOnlyPackages(JavaFileManager originalFm, Set<String> phantoms) {
        Set<String> candidatePackages = new HashSet<>();
        for (String binary : phantoms) {
            int lastDot = binary.lastIndexOf('.');
            if (lastDot > 0) {
                candidatePackages.add(binary.substring(0, lastDot));
            }
        }
        Set<String> phantomOnly = new HashSet<>();
        for (String pkg : candidatePackages) {
            if (!packageExistsOutsidePhantoms(originalFm, pkg)) {
                phantomOnly.add(pkg);
            }
        }
        return Collections.unmodifiableSet(phantomOnly);
    }

    private static boolean packageExistsOutsidePhantoms(JavaFileManager fileManager, String pkg) {
        for (JavaFileManager.Location location : CLASS_LOOKUP_LOCATIONS) {
            try {
                Iterable<JavaFileObject> entries = fileManager.list(location, pkg, PACKAGE_CONTENT_KINDS, false);
                if (entries.iterator().hasNext()) {
                    return true;
                }
            } catch (IOException | RuntimeException e) {
                // Location not supported by this file manager — try the next one.
            }
        }
        return false;
    }

    /**
     * Reads the direct superclass of a binary class from the compilation file manager —
     * covers classes compiled in a previous round, external {@code -classpath} jars, and
     * platform/ct.sym classes invisible to the compiler JVM's classloaders.
     */
    private static @Nullable String resolveSuperName(JavaFileManager fm, String internalName, JabelLogger logger) {
        String binaryName = internalName.replace('/', '.');
        for (JavaFileManager.Location location : CLASS_LOOKUP_LOCATIONS) {
            try {
                JavaFileObject jfo = fm.getJavaFileForInput(location, binaryName, JavaFileObject.Kind.CLASS);
                if (jfo == null) {
                    continue;
                }
                try (InputStream in = jfo.openInputStream()) {
                    return new ClassReader(in).getSuperName();
                }
            } catch (IOException | RuntimeException | LinkageError e) {
                logger.trace(
                        "Superclass lookup for {} failed on {}: {}", internalName, location.getName(), e.toString());
            }
        }
        return null;
    }
}
