package net.morphismmc.jabel.maven;

import org.apache.maven.model.Build;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MavenCompilerConfiguratorTest {

    @Test
    void injectsDefaultsIntoCleanProjectIdempotently() {
        MavenProject project = new MavenProject();
        JabelMavenConfig config = JabelMavenConfig.defaults();

        assertTrue(MavenCompilerConfigurator.configureProject(project, config, null));
        // Second pass must not duplicate args or annotationProcessorPaths
        assertTrue(MavenCompilerConfigurator.configureProject(project, config, null));

        Plugin compiler = findCompilerPlugin(project);
        assertNotNull(compiler);
        Xpp3Dom dom = (Xpp3Dom) compiler.getConfiguration();
        assertNotNull(dom);
        assertEquals("true", dom.getChild("fork").getValue());
        assertEquals("8", dom.getChild("release").getValue());

        List<String> args = readArgValues(dom.getChild("compilerArgs"));
        assertEquals(MavenCompilerConfigurator.REQUIRED_ADD_OPENS.size(), args.size());
        for (String open : MavenCompilerConfigurator.REQUIRED_ADD_OPENS) {
            assertTrue(args.contains("-J" + open), "Missing add-opens arg: " + open);
        }

        Xpp3Dom paths = dom.getChild("annotationProcessorPaths");
        assertNotNull(paths);
        assertEquals(1, paths.getChildCount());
        Xpp3Dom path = paths.getChild(0);
        assertEquals("net.morphismmc", path.getChild("groupId").getValue());
        assertEquals("jabel-javac-plugin", path.getChild("artifactId").getValue());
        assertEquals(JabelMavenConfig.DEFAULT_VERSION, path.getChild("version").getValue());
    }

    @Test
    void preservesUserArgsProcessorsAndCustomRelease() {
        MavenProject project = new MavenProject();
        Build build = new Build();
        Plugin existing = new Plugin();
        existing.setGroupId("org.apache.maven.plugins");
        existing.setArtifactId("maven-compiler-plugin");

        Xpp3Dom dom = new Xpp3Dom("configuration");
        Xpp3Dom rel = new Xpp3Dom("release");
        rel.setValue("11");
        dom.addChild(rel);

        Xpp3Dom compilerArgs = new Xpp3Dom("compilerArgs");
        Xpp3Dom customArg = new Xpp3Dom("arg");
        customArg.setValue("-parameters");
        compilerArgs.addChild(customArg);
        dom.addChild(compilerArgs);

        Xpp3Dom paths = new Xpp3Dom("annotationProcessorPaths");
        Xpp3Dom lombok = new Xpp3Dom("path");
        Xpp3Dom lg = new Xpp3Dom("groupId");
        lg.setValue("org.projectlombok");
        Xpp3Dom la = new Xpp3Dom("artifactId");
        la.setValue("lombok");
        lombok.addChild(lg);
        lombok.addChild(la);
        paths.addChild(lombok);
        dom.addChild(paths);

        existing.setConfiguration(dom);

        PluginExecution mainExec = new PluginExecution();
        mainExec.setId("default-compile");
        Xpp3Dom mainExecDom = new Xpp3Dom("configuration");
        Xpp3Dom mainArgs = new Xpp3Dom("compilerArgs");
        Xpp3Dom extra = new Xpp3Dom("arg");
        extra.setValue("-Xlint:all");
        mainArgs.addChild(extra);
        mainExecDom.addChild(mainArgs);
        mainExec.setConfiguration(mainExecDom);
        existing.addExecution(mainExec);

        PluginExecution testExec = new PluginExecution();
        testExec.setId("default-testCompile");
        Xpp3Dom testExecDom = new Xpp3Dom("configuration");
        Xpp3Dom testArgs = new Xpp3Dom("compilerArgs");
        Xpp3Dom testArg = new Xpp3Dom("arg");
        testArg.setValue("-Xlint:none");
        testArgs.addChild(testArg);
        testExecDom.addChild(testArgs);
        testExec.setConfiguration(testExecDom);
        existing.addExecution(testExec);

        build.addPlugin(existing);
        project.setBuild(build);

        JabelMavenConfig config = new JabelMavenConfig(
                true,
                new java.util.LinkedHashSet<>(List.of("switch-patterns", "sealed")),
                true,
                true,
                true,
                false,
                "net.morphismmc",
                "jabel-javac-plugin",
                "2.0.0"
        );

        assertTrue(MavenCompilerConfigurator.configureProject(project, config, null));

        Xpp3Dom updated = (Xpp3Dom) existing.getConfiguration();
        assertEquals("11", updated.getChild("release").getValue());
        List<String> args = readArgValues(updated.getChild("compilerArgs"));
        assertTrue(args.contains("-parameters"));
        assertTrue(args.contains("-Xplugin:jabel disable=switch-patterns,sealed keep-sealed-metadata debug"));

        Xpp3Dom updatedPaths = updated.getChild("annotationProcessorPaths");
        assertEquals(2, updatedPaths.getChildCount());
        assertEquals("lombok", updatedPaths.getChild(0).getChild("artifactId").getValue());
        assertEquals("jabel-javac-plugin", updatedPaths.getChild(1).getChild("artifactId").getValue());
        assertEquals("2.0.0", updatedPaths.getChild(1).getChild("version").getValue());

        List<String> mainExecArgs = readArgValues(mainExecDom.getChild("compilerArgs"));
        assertTrue(mainExecArgs.contains("-Xlint:all"));
        assertTrue(mainExecArgs.contains("-Xplugin:jabel disable=switch-patterns,sealed keep-sealed-metadata debug"));

        // includeTests == false -> test-compile execution is untouched
        List<String> testExecArgs = readArgValues(testExecDom.getChild("compilerArgs"));
        assertEquals(List.of("-Xlint:none"), testExecArgs);
    }

    @Test
    void parsesDomConfigurationAndSkipsWhenDisabled() {
        Xpp3Dom configDom = new Xpp3Dom("configuration");
        addTextNode(configDom, "enabled", "false");
        addTextNode(configDom, "keepSealedMetadata", "true");
        addTextNode(configDom, "debug", "true");
        addTextNode(configDom, "includeTests", "true");
        Xpp3Dom disabled = new Xpp3Dom("disabledModules");
        addTextNode(disabled, "module", "records, unnamed-variables");
        configDom.addChild(disabled);

        JabelMavenConfig parsed = JabelMavenConfig.fromDom(configDom);
        assertFalse(parsed.enabled());
        assertTrue(parsed.keepSealedMetadata());
        assertTrue(parsed.debug());
        assertTrue(parsed.includeTests());
        assertEquals(Set.of("records", "unnamed-variables"), parsed.disabledModules());
        assertEquals("-Xplugin:jabel disable=records,unnamed-variables keep-sealed-metadata debug", parsed.buildXPluginArg());

        MavenProject project = new MavenProject();
        assertFalse(MavenCompilerConfigurator.configureProject(project, parsed, null));
        assertNull(findCompilerPlugin(project));
    }

    private static Plugin findCompilerPlugin(MavenProject project) {
        if (project.getBuild() == null) {
            return null;
        }
        return project.getBuild().getPlugins().stream()
                .filter(p -> "maven-compiler-plugin".equals(p.getArtifactId()))
                .findFirst()
                .orElse(null);
    }

    private static List<String> readArgValues(Xpp3Dom compilerArgs) {
        List<String> list = new ArrayList<>();
        if (compilerArgs != null) {
            for (Xpp3Dom child : compilerArgs.getChildren("arg")) {
                list.add(child.getValue());
            }
        }
        return list;
    }

    private static void addTextNode(Xpp3Dom parent, String name, String value) {
        Xpp3Dom child = new Xpp3Dom(name);
        child.setValue(value);
        parent.addChild(child);
    }
}
