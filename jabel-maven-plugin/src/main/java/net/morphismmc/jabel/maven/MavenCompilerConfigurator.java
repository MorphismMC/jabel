package net.morphismmc.jabel.maven;

import org.apache.maven.model.Build;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Mutates {@code maven-compiler-plugin} configuration on a {@link MavenProject} so Jabel runs
 * cleanly under JDK 17/21/25 without manual {@code --add-opens}, {@code fork}, or annotation-processor setup.
 */
public final class MavenCompilerConfigurator {

    public static final String MAVEN_COMPILER_GROUP_ID = "org.apache.maven.plugins";
    public static final String MAVEN_COMPILER_ARTIFACT_ID = "maven-compiler-plugin";

    // Keep in sync with the canonical list in jabel-javac-plugin:
    // net.morphismmc.jabel.javac.JavacInternals#REQUIRED_ADD_OPENS
    // (verified by AddOpensParityTest; see root AGENTS.md).
    public static final List<String> REQUIRED_ADD_OPENS = List.of(
            "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED"
    );

    private MavenCompilerConfigurator() {
    }

    /**
     * Returns the full list of compiler arguments that Jabel injects into {@code <compilerArgs>}.
     */
    public static List<String> compilerArgsFor(JabelMavenConfig config) {
        Objects.requireNonNull(config, "config");
        List<String> args = new ArrayList<>(REQUIRED_ADD_OPENS.size() + 1);
        for (String open : REQUIRED_ADD_OPENS) {
            args.add("-J" + open);
        }
        String xplugin = config.buildXPluginArg();
        if (xplugin != null) {
            args.add(xplugin);
        }
        return CollectionsHelper.unmodifiableCopy(args);
    }

    public static boolean configureProject(MavenProject project, JabelMavenConfig config, Consumer<String> logger) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(config, "config");
        if (!config.enabled()) {
            return false;
        }

        Build build = project.getBuild();
        if (build == null) {
            build = new Build();
            project.setBuild(build);
        }

        Plugin compilerPlugin = findCompilerPlugin(build.getPlugins());
        if (compilerPlugin == null) {
            compilerPlugin = new Plugin();
            compilerPlugin.setGroupId(MAVEN_COMPILER_GROUP_ID);
            compilerPlugin.setArtifactId(MAVEN_COMPILER_ARTIFACT_ID);
            build.addPlugin(compilerPlugin);
        }

        Xpp3Dom pluginConfig = asDom(compilerPlugin.getConfiguration());
        applyCompilerConfig(pluginConfig, config, true);
        compilerPlugin.setConfiguration(pluginConfig);

        for (PluginExecution execution : compilerPlugin.getExecutions()) {
            if (!(execution.getConfiguration() instanceof Xpp3Dom execDom)) {
                continue;
            }
            boolean isTestCompile = "default-testCompile".equals(execution.getId())
                    || "test-compile".equals(execution.getPhase());
            if (isTestCompile && !config.includeTests()) {
                continue;
            }
            applyExecutionOverlay(execDom, config);
        }

        if (logger != null) {
            logger.accept("Configured maven-compiler-plugin for Jabel ("
                    + config.pluginGroupId() + ":" + config.pluginArtifactId() + ":" + config.pluginVersion() + ")");
        }
        return true;
    }

    private static void applyCompilerConfig(Xpp3Dom dom, JabelMavenConfig config, boolean allowSetRelease) {
        setChildIfAbsent(dom, "fork", "true");
        if (allowSetRelease
                && config.configureRelease8()
                && dom.getChild("release") == null
                && dom.getChild("source") == null
                && dom.getChild("target") == null) {
            setChildValue(dom, "release", "8");
        }
        mergeCompilerArgs(dom, config);
        mergeAnnotationProcessorPath(dom, config);
    }

    private static void applyExecutionOverlay(Xpp3Dom execDom, JabelMavenConfig config) {
        if (execDom.getChild("fork") != null) {
            setChildValue(execDom, "fork", "true");
        }
        if (execDom.getChild("compilerArgs") != null) {
            mergeCompilerArgs(execDom, config);
        }
        if (execDom.getChild("annotationProcessorPaths") != null) {
            mergeAnnotationProcessorPath(execDom, config);
        }
    }

    private static void mergeCompilerArgs(Xpp3Dom dom, JabelMavenConfig config) {
        Xpp3Dom compilerArgs = getOrCreateChild(dom, "compilerArgs");
        Set<String> existing = new LinkedHashSet<>();
        for (Xpp3Dom arg : compilerArgs.getChildren("arg")) {
            if (arg.getValue() != null) {
                existing.add(arg.getValue().trim());
            }
        }
        for (String required : compilerArgsFor(config)) {
            if (!existing.contains(required)) {
                Xpp3Dom argNode = new Xpp3Dom("arg");
                argNode.setValue(required);
                compilerArgs.addChild(argNode);
                existing.add(required);
            }
        }
    }

    private static void mergeAnnotationProcessorPath(Xpp3Dom dom, JabelMavenConfig config) {
        Xpp3Dom pathsNode = getOrCreateChild(dom, "annotationProcessorPaths");
        for (Xpp3Dom pathNode : pathsNode.getChildren("path")) {
            String gid = childValue(pathNode, "groupId");
            String aid = childValue(pathNode, "artifactId");
            if (config.pluginGroupId().equals(gid) && config.pluginArtifactId().equals(aid)) {
                setChildIfAbsent(pathNode, "version", config.pluginVersion());
                return;
            }
        }

        Xpp3Dom newPath = new Xpp3Dom("path");
        setChildValue(newPath, "groupId", config.pluginGroupId());
        setChildValue(newPath, "artifactId", config.pluginArtifactId());
        setChildValue(newPath, "version", config.pluginVersion());
        pathsNode.addChild(newPath);
    }

    private static Plugin findCompilerPlugin(List<Plugin> plugins) {
        if (plugins == null) {
            return null;
        }
        for (Plugin plugin : plugins) {
            String gid = plugin.getGroupId();
            String aid = plugin.getArtifactId();
            if ((gid == null || MAVEN_COMPILER_GROUP_ID.equals(gid))
                    && MAVEN_COMPILER_ARTIFACT_ID.equals(aid)) {
                return plugin;
            }
        }
        return null;
    }

    private static Xpp3Dom asDom(Object configuration) {
        if (configuration instanceof Xpp3Dom dom) {
            return dom;
        }
        return new Xpp3Dom("configuration");
    }

    private static Xpp3Dom getOrCreateChild(Xpp3Dom parent, String name) {
        Xpp3Dom child = parent.getChild(name);
        if (child == null) {
            child = new Xpp3Dom(name);
            parent.addChild(child);
        }
        return child;
    }

    private static void setChildIfAbsent(Xpp3Dom parent, String name, String value) {
        Xpp3Dom existing = parent.getChild(name);
        if (existing == null || existing.getValue() == null || existing.getValue().isBlank()) {
            setChildValue(parent, name, value);
        }
    }

    private static void setChildValue(Xpp3Dom parent, String name, String value) {
        Xpp3Dom child = parent.getChild(name);
        if (child == null) {
            child = new Xpp3Dom(name);
            parent.addChild(child);
        }
        child.setValue(value);
    }

    private static String childValue(Xpp3Dom parent, String name) {
        Xpp3Dom child = parent.getChild(name);
        return child != null && child.getValue() != null ? child.getValue().trim() : null;
    }

    private static final class CollectionsHelper {
        static List<String> unmodifiableCopy(List<String> list) {
            return List.copyOf(list);
        }
    }
}
