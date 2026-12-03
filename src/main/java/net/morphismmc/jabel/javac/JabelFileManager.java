package net.morphismmc.jabel.javac;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.ForwardingJavaFileObject;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import net.morphismmc.jabel.lowering.LoweringContext;
import net.morphismmc.jabel.lowering.LoweringPipeline;
import org.jspecify.annotations.Nullable;

/**
 * Bidirectional {@link JavaFileManager} wrapper:
 * <ul>
 *   <li><b>Input</b>: injects sanitized Phantom Symbol class files into platform / {@code java.base} locations
 *       under {@code --release 8}</li>
 *   <li><b>Output</b>: intercepts {@code CLASS_OUTPUT} class writes and runs {@link LoweringPipeline}
 *       in-memory before bytes are persisted to disk or output storage</li>
 * </ul>
 */
class JabelFileManager extends ForwardingJavaFileManager<JavaFileManager> {

    private final Map<String, Set<String>> phantomsByPackage;
    private final Set<String> phantomBinaryNames;
    private final LoweringPipeline pipeline;
    private final LoweringContext loweringContext;

    protected JabelFileManager(
            JavaFileManager fileManager,
            Set<String> phantomBinaryNames,
            LoweringPipeline pipeline,
            LoweringContext loweringContext) {
        super(fileManager);
        this.phantomBinaryNames = Set.copyOf(phantomBinaryNames);
        this.pipeline = pipeline;
        this.loweringContext = loweringContext;
        this.phantomsByPackage = indexByPackage(phantomBinaryNames);
    }

    public static JavaFileManager wrap(
            JavaFileManager delegate,
            Set<String> phantomBinaryNames,
            LoweringPipeline pipeline,
            LoweringContext loweringContext) {
        if (delegate instanceof StandardJavaFileManager std) {
            return new StandardJabelFileManager(std, phantomBinaryNames, pipeline, loweringContext);
        }
        return new JabelFileManager(delegate, phantomBinaryNames, pipeline, loweringContext);
    }

    private static Map<String, Set<String>> indexByPackage(Set<String> binaryNames) {
        Map<String, Set<String>> map = new HashMap<>();
        for (String binaryName : binaryNames) {
            int lastDot = binaryName.lastIndexOf('.');
            String pkg = lastDot > 0 ? binaryName.substring(0, lastDot) : "";
            map.computeIfAbsent(pkg, k -> new HashSet<>()).add(binaryName);
        }
        return map;
    }

    private static boolean isSystemJavaBaseLocation(@Nullable Location location) {
        if (location == null) {
            return false;
        }
        if (location == StandardLocation.PLATFORM_CLASS_PATH) {
            return true;
        }
        String name = location.getName();
        return name.contains("java.base");
    }

    @Override
    public Iterable<JavaFileObject> list(
            Location location, String packageName, Set<JavaFileObject.Kind> kinds, boolean recurse) throws IOException {
        Iterable<JavaFileObject> base = super.list(location, packageName, kinds, recurse);
        if (!kinds.contains(JavaFileObject.Kind.CLASS) || !isSystemJavaBaseLocation(location)) {
            return base;
        }

        List<String> matchingPhantoms = collectMatchingPhantoms(packageName, recurse);
        if (matchingPhantoms.isEmpty()) {
            return base;
        }

        List<JavaFileObject> result = new ArrayList<>();
        Set<String> existingBinaryNames = new HashSet<>();
        for (JavaFileObject jfo : base) {
            result.add(jfo);
            String inferred = super.inferBinaryName(location, jfo);
            if (inferred != null) {
                existingBinaryNames.add(inferred);
            }
        }
        for (String phantom : matchingPhantoms) {
            if (!existingBinaryNames.contains(phantom)) {
                byte[] stub = PhantomStubGenerator.findSanitizedStub(phantom, loweringContext.logger());
                if (stub != null) {
                    loweringContext
                            .logger()
                            .trace(
                                    "Injected phantom stub {} into {} (list {})",
                                    phantom,
                                    location.getName(),
                                    packageName);
                    result.add(new PhantomClassFileObject(phantom, stub));
                }
            }
        }
        return result;
    }

    private List<String> collectMatchingPhantoms(String packageName, boolean recurse) {
        List<String> matches = new ArrayList<>();
        Set<String> exact = phantomsByPackage.get(packageName);
        if (exact != null) {
            matches.addAll(exact);
        }
        if (recurse) {
            String prefix = packageName.isEmpty() ? "" : packageName + ".";
            for (Map.Entry<String, Set<String>> entry : phantomsByPackage.entrySet()) {
                String pkg = entry.getKey();
                if (!pkg.equals(packageName) && pkg.startsWith(prefix)) {
                    matches.addAll(entry.getValue());
                }
            }
        }
        return matches;
    }

    @Override
    public @Nullable JavaFileObject getJavaFileForInput(Location location, String className, JavaFileObject.Kind kind)
            throws IOException {
        JavaFileObject existing = super.getJavaFileForInput(location, className, kind);
        if (existing == null
                && kind == JavaFileObject.Kind.CLASS
                && isSystemJavaBaseLocation(location)
                && phantomBinaryNames.contains(className)) {
            byte[] stub = PhantomStubGenerator.findSanitizedStub(className, loweringContext.logger());
            if (stub != null) {
                loweringContext
                        .logger()
                        .trace(
                                "Injected phantom stub {} into {} (input lookup)",
                                className,
                                location != null ? location.getName() : "<null>");
                return new PhantomClassFileObject(className, stub);
            }
        }
        return existing;
    }

    @Override
    public String inferBinaryName(Location location, JavaFileObject file) {
        if (file instanceof PhantomClassFileObject phantom) {
            return phantom.binaryName();
        }
        return super.inferBinaryName(location, file);
    }

    @Override
    public boolean isSameFile(FileObject a, FileObject b) {
        if (a instanceof PhantomClassFileObject || b instanceof PhantomClassFileObject) {
            return Objects.equals(a, b) || a.toUri().equals(b.toUri());
        }
        return super.isSameFile(a, b);
    }

    @Override
    public boolean contains(Location location, FileObject fo) throws IOException {
        if (fo instanceof PhantomClassFileObject) {
            return isSystemJavaBaseLocation(location);
        }
        return super.contains(location, fo);
    }

    @Override
    public JavaFileObject getJavaFileForOutput(
            Location location, String className, JavaFileObject.Kind kind, FileObject sibling) throws IOException {
        JavaFileObject delegateOut = super.getJavaFileForOutput(location, className, kind, sibling);
        if (location == StandardLocation.CLASS_OUTPUT && kind == JavaFileObject.Kind.CLASS) {
            return new LoweringJavaFileObject(delegateOut, pipeline, loweringContext);
        }
        return delegateOut;
    }

    private static final class PhantomClassFileObject extends javax.tools.SimpleJavaFileObject {
        private final String binaryName;
        private final byte[] bytes;

        PhantomClassFileObject(String binaryName, byte[] bytes) {
            super(URI.create("jabel-phantom:///" + binaryName.replace('.', '/') + ".class"), Kind.CLASS);
            this.binaryName = binaryName;
            this.bytes = bytes;
        }

        String binaryName() {
            return binaryName;
        }

        @Override
        public InputStream openInputStream() {
            return new ByteArrayInputStream(bytes);
        }
    }

    private static final class LoweringJavaFileObject extends ForwardingJavaFileObject<JavaFileObject> {
        private final LoweringPipeline pipeline;
        private final LoweringContext context;

        LoweringJavaFileObject(JavaFileObject delegate, LoweringPipeline pipeline, LoweringContext context) {
            super(delegate);
            this.pipeline = pipeline;
            this.context = context;
        }

        @Override
        public OutputStream openOutputStream() throws IOException {
            return new ByteArrayOutputStream(4096) {
                private final AtomicBoolean closed = new AtomicBoolean(false);

                @Override
                public void close() throws IOException {
                    if (!closed.compareAndSet(false, true)) {
                        return;
                    }
                    byte[] rawBytes = toByteArray();
                    byte[] lowered = pipeline.transform(rawBytes, context);
                    try (OutputStream out = fileObject.openOutputStream()) {
                        out.write(lowered);
                    }
                }
            };
        }
    }

    /**
     * Preserves {@link StandardJavaFileManager} contract when the underlying file manager implements it
     * (required by Gradle incremental compilation and many javac integrations).
     */
    private static final class StandardJabelFileManager extends JabelFileManager implements StandardJavaFileManager {

        private final StandardJavaFileManager std;

        StandardJabelFileManager(
                StandardJavaFileManager fileManager,
                Set<String> phantomBinaryNames,
                LoweringPipeline pipeline,
                LoweringContext loweringContext) {
            super(fileManager, phantomBinaryNames, pipeline, loweringContext);
            this.std = fileManager;
        }

        @Override
        public Iterable<? extends JavaFileObject> getJavaFileObjectsFromFiles(Iterable<? extends File> files) {
            return std.getJavaFileObjectsFromFiles(files);
        }

        @Override
        public Iterable<? extends JavaFileObject> getJavaFileObjects(File... files) {
            return std.getJavaFileObjects(files);
        }

        @Override
        public Iterable<? extends JavaFileObject> getJavaFileObjectsFromPaths(Collection<? extends Path> paths) {
            return std.getJavaFileObjectsFromPaths(paths);
        }

        @Override
        public Iterable<? extends JavaFileObject> getJavaFileObjects(Path... paths) {
            return std.getJavaFileObjects(paths);
        }

        @Override
        public Iterable<? extends JavaFileObject> getJavaFileObjectsFromStrings(Iterable<String> names) {
            return std.getJavaFileObjectsFromStrings(names);
        }

        @Override
        public Iterable<? extends JavaFileObject> getJavaFileObjects(String... names) {
            return std.getJavaFileObjects(names);
        }

        @Override
        public void setLocation(Location location, Iterable<? extends File> files) throws IOException {
            std.setLocation(location, files);
        }

        @Override
        public void setLocationFromPaths(Location location, Collection<? extends Path> paths) throws IOException {
            std.setLocationFromPaths(location, paths);
        }

        @Override
        public void setLocationForModule(Location location, String moduleName, Collection<? extends Path> paths)
                throws IOException {
            std.setLocationForModule(location, moduleName, paths);
        }

        @Override
        public Iterable<? extends File> getLocation(Location location) {
            return std.getLocation(location);
        }

        @Override
        public Iterable<? extends Path> getLocationAsPaths(Location location) {
            return std.getLocationAsPaths(location);
        }

        @Override
        public Path asPath(FileObject file) {
            return std.asPath(file);
        }

        @Override
        public void setPathFactory(PathFactory factory) {
            std.setPathFactory(factory);
        }
    }
}
