package net.morphismmc.jabel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Tier 1 in-memory javac compiler test harness using {@link ToolProvider#getSystemJavaCompiler()}.
 */
public final class InMemoryCompilerHarness {

    public record CompilationResult(
            boolean success,
            List<Diagnostic<? extends JavaFileObject>> diagnostics,
            Map<String, byte[]> classes,
            String output) {
        public String formattedDiagnostics() {
            StringBuilder sb = new StringBuilder();
            for (Diagnostic<? extends JavaFileObject> d : diagnostics) {
                sb.append(d.getKind())
                        .append(": ")
                        .append(d.getMessage(Locale.ROOT))
                        .append('\n');
            }
            return sb.toString();
        }

        public ClassLoader toClassLoader() {
            return new InMemoryClassLoader(classes);
        }
    }

    public static CompilationResult compile(Map<String, String> sources, String... pluginArgs) {
        return compileWithOptions(sources, List.of(), pluginArgs);
    }

    public static CompilationResult compileWithOptions(
            Map<String, String> sources, List<String> extraJavacOptions, String... pluginArgs) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("System JavaCompiler unavailable");
        }
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        StandardJavaFileManager stdFm =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8);

        Map<String, byte[]> outputClasses = new LinkedHashMap<>();
        JavaFileManager memFm = new ForwardingJavaFileManager<>(stdFm) {
            @Override
            public JavaFileObject getJavaFileForOutput(
                    Location location, String className, JavaFileObject.Kind kind, FileObject sibling) {
                return new SimpleJavaFileObject(
                        URI.create("mem:///" + className.replace('.', '/') + kind.extension), kind) {
                    @Override
                    public OutputStream openOutputStream() {
                        return new ByteArrayOutputStream() {
                            @Override
                            public void close() throws IOException {
                                super.close();
                                outputClasses.put(className, toByteArray());
                            }
                        };
                    }
                };
            }
        };

        List<JavaFileObject> compilationUnits = new ArrayList<>(sources.size());
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            compilationUnits.add(
                    new SimpleJavaFileObject(
                            URI.create("string:///" + entry.getKey().replace('.', '/') + ".java"),
                            JavaFileObject.Kind.SOURCE) {
                        @Override
                        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                            return entry.getValue();
                        }
                    });
        }

        List<String> options = new ArrayList<>();
        boolean callerSetsRelease = extraJavacOptions != null
                && (extraJavacOptions.contains("--release")
                        || extraJavacOptions.contains("-release")
                        || extraJavacOptions.contains("-source")
                        || extraJavacOptions.contains("-target")
                        || extraJavacOptions.contains("--target"));
        if (!callerSetsRelease) {
            options.add("--release");
            options.add("8");
        }
        if (extraJavacOptions != null) {
            options.addAll(extraJavacOptions);
        }
        if (pluginArgs != null && pluginArgs.length > 0) {
            options.add("-Xplugin:jabel " + String.join(" ", pluginArgs));
        }

        StringWriter compilerOut = new StringWriter();
        JavaCompiler.CompilationTask task =
                compiler.getTask(compilerOut, memFm, diagnostics, options, null, compilationUnits);
        boolean ok = Boolean.TRUE.equals(task.call());
        return new CompilationResult(ok, diagnostics.getDiagnostics(), outputClasses, compilerOut.toString());
    }

    public static CompilationResult compileAndAudit(Map<String, String> sources, String... pluginArgs) {
        CompilationResult result = compile(sources, pluginArgs);
        if (!result.success()) {
            throw new AssertionError("Compilation failed:\n" + result.formattedDiagnostics());
        }
        boolean allowSealed = pluginArgs != null && List.of(pluginArgs).contains("keep-sealed-metadata");
        for (Map.Entry<String, byte[]> entry : result.classes().entrySet()) {
            BytecodeAuditor.auditJava8Strict(entry.getKey(), entry.getValue(), allowSealed);
        }
        return result;
    }

    private static final class InMemoryClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        InMemoryClassLoader(Map<String, byte[]> classes) {
            super(InMemoryCompilerHarness.class.getClassLoader());
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name);
            if (bytes == null) {
                return super.findClass(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
