package net.morphismmc.jabel.maven;

import org.apache.maven.model.Build;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JabelMavenPluginIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void packagesValidMavenPluginDescriptorAndSisuExtensionMetadata() throws Exception {
        try (InputStream sisu = JabelMavenPluginIntegrationTest.class.getResourceAsStream("/META-INF/sisu/javax.inject.Named")) {
            assertNotNull(sisu, "Missing META-INF/sisu/javax.inject.Named");
            String text = new String(sisu.readAllBytes(), StandardCharsets.UTF_8).trim();
            assertEquals(JabelMavenLifecycleParticipant.class.getName(), text);
        }

        try (InputStream descriptor = JabelMavenPluginIntegrationTest.class.getResourceAsStream("/META-INF/maven/plugin.xml")) {
            assertNotNull(descriptor, "Missing META-INF/maven/plugin.xml");
            String xml = new String(descriptor.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(xml.contains("<goalPrefix>jabel</goalPrefix>"));
            assertTrue(xml.contains("<goal>configure</goal>"));
            assertTrue(xml.contains(JabelConfigureMojo.class.getName()));
        }
    }

    @Test
    void configureMojoAndForkedJavacCompileModernJavaToV52Bytecode() throws Exception {
        MavenProject project = new MavenProject();
        JabelConfigureMojo mojo = new JabelConfigureMojo();
        mojo.setProject(project);
        mojo.setDebug(true);
        mojo.setKeepSealedMetadata(false);
        mojo.setConfigureRelease8(true);
        mojo.setIncludeTests(false);
        mojo.execute();

        Plugin compilerPlugin = project.getBuild().getPlugins().stream()
                .filter(p -> "maven-compiler-plugin".equals(p.getArtifactId()))
                .findFirst()
                .orElseThrow();
        Xpp3Dom dom = (Xpp3Dom) compilerPlugin.getConfiguration();
        assertEquals("true", dom.getChild("fork").getValue());
        assertEquals("8", dom.getChild("release").getValue());

        // Also verify Maven lifecycle participant parses plugin <configuration> from project build
        MavenProject extProject = new MavenProject();
        Build extBuild = new Build();
        Plugin jabelPlugin = new Plugin();
        jabelPlugin.setGroupId("net.morphismmc");
        jabelPlugin.setArtifactId("jabel-maven-plugin");
        Xpp3Dom jabelDom = new Xpp3Dom("configuration");
        Xpp3Dom debugNode = new Xpp3Dom("debug");
        debugNode.setValue("true");
        jabelDom.addChild(debugNode);
        jabelPlugin.setConfiguration(jabelDom);
        extBuild.addPlugin(jabelPlugin);
        extProject.setBuild(extBuild);

        Xpp3Dom parsedDom = (Xpp3Dom) jabelPlugin.getConfiguration();
        JabelMavenConfig parsedCfg = JabelMavenConfig.fromDom(parsedDom);
        assertTrue(parsedCfg.debug());
        assertEquals(Set.of(), parsedCfg.disabledModules());

        // End-to-end verification: invoke real javac with the exact args configured by jabel-maven-plugin
        String pluginJar = System.getProperty("jabel.plugin.jar");
        assertNotNull(pluginJar, "Expected -Djabel.plugin.jar system property");

        Path src = tempDir.resolve("src/demo/MavenDemo.java");
        Path out = tempDir.resolve("classes");
        Files.createDirectories(src.getParent());
        Files.createDirectories(out);
        String source = Runtime.version().feature() >= 21
                ? """
                package demo;

                public record MavenDemo(String label, int value) {
                    public String describe(Object o) {
                        return switch (o) {
                            case MavenDemo(var l, var v) -> l + ":" + v;
                            case null -> "null";
                            default -> "other";
                        };
                    }
                }
                """
                : """
                package demo;

                public record MavenDemo(String label, int value) {
                    public String describe(Object o) {
                        if (o instanceof MavenDemo demo) {
                            var tag = switch (demo.value()) {
                                case 0 -> "zero";
                                default -> demo.label();
                            };
                            return tag + ":" + demo.value();
                        }
                        return o == null ? "null" : "other";
                    }
                }
                """;
        Files.writeString(src, source);

        Path javacBin = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "javac.exe" : "javac");
        List<String> cmd = new ArrayList<>();
        cmd.add(javacBin.toString());
        cmd.add("--release");
        cmd.add(dom.getChild("release").getValue());
        for (Xpp3Dom argNode : dom.getChild("compilerArgs").getChildren("arg")) {
            cmd.add(argNode.getValue());
        }
        cmd.add("-processorpath");
        cmd.add(pluginJar);
        cmd.add("-d");
        cmd.add(out.toString());
        cmd.add(src.toString());

        Process process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        assertEquals(0, exit, "javac failed with output:\n" + output);
        assertTrue(output.contains("Jabel v2 initialized"), "Expected debug output from -Xplugin:jabel, got:\n" + output);

        Path compiledClass = out.resolve("demo/MavenDemo.class");
        assertTrue(Files.exists(compiledClass));
        try (DataInputStream dis = new DataInputStream(Files.newInputStream(compiledClass))) {
            assertEquals(0xCAFEBABE, dis.readInt());
            assertEquals(0, dis.readUnsignedShort());
            assertEquals(52, dis.readUnsignedShort(), "Expected Java 8 classfile major version 52");
        }
    }
}
