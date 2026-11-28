package net.morphismmc.jabel.gradle;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JabelGradlePluginFunctionalTest {

    @TempDir
    Path projectDir;

    @Test
    void compilesModernJavaToJava8WithForkAndAddOpens() throws Exception {
        String pluginJarPath = System.getProperty("jabel.plugin.jar").replace("\\", "/");

        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'test-consumer'\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'java'
                    id 'net.morphismmc.jabel'
                }

                dependencies {
                    jabelCompilerPlugin files('%s')
                }

                jabel {
                    debug = true
                }
                """.formatted(pluginJarPath));

        Path src = projectDir.resolve("src/main/java/demo/Sample.java");
        Files.createDirectories(src.getParent());
        String source = Runtime.version().feature() >= 21
                ? """
                package demo;

                public record Sample(String name, int value) {
                    public static String describe(Object o) {
                        return switch (o) {
                            case Sample(var n, var v) when v > 0 -> n + ":" + v;
                            case Sample s -> "zero:" + s.name();
                            case null -> "null";
                            default -> "other";
                        };
                    }
                }
                """
                : """
                package demo;

                public record Sample(String name, int value) {
                    public static String describe(Object o) {
                        if (o instanceof Sample s) {
                            var prefix = switch (s.value()) {
                                case 0 -> "zero";
                                default -> s.name();
                            };
                            return prefix + ":" + s.value();
                        }
                        return o == null ? "null" : "other";
                    }
                }
                """;
        Files.writeString(src, source);

        BuildResult result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileJava", "--info")
                .build();

        assertEquals(TaskOutcome.SUCCESS, result.task(":compileJava").getOutcome());
        assertTrue(result.getOutput().contains("Jabel v2 initialized"), "Expected Jabel debug banner");

        Path classFile = projectDir.resolve("build/classes/java/main/demo/Sample.class");
        assertTrue(Files.exists(classFile));
        try (DataInputStream dis = new DataInputStream(Files.newInputStream(classFile))) {
            int magic = dis.readInt();
            int minor = dis.readUnsignedShort();
            int major = dis.readUnsignedShort();
            assertEquals(0xCAFEBABE, magic);
            assertEquals(0, minor);
            assertEquals(52, major, "Expected Java 8 classfile major version 52");
        }
    }

    @Test
    void synchronizesIdeaAndEclipseLanguageLevelWhileTargetingJava8() throws Exception {
        String pluginJarPath = System.getProperty("jabel.plugin.jar").replace("\\", "/");

        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'ide-sync-consumer'\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'java'
                    id 'eclipse'
                    id 'net.morphismmc.jabel'
                }

                java {
                    toolchain {
                        languageVersion = JavaLanguageVersion.of(21)
                    }
                }

                dependencies {
                    jabelCompilerPlugin files('%s')
                }

                tasks.register('verifyIdeModels') {
                    doLast {
                        def ideaExt = project.extensions.getByType(org.gradle.plugins.ide.idea.model.IdeaModel)
                        def eclipseExt = project.extensions.getByType(org.gradle.plugins.ide.eclipse.model.EclipseModel)
                        println "IDEA_MODULE_LANG=" + ideaExt.module.languageLevel.level
                        println "IDEA_MODULE_TARGET=" + ideaExt.module.targetBytecodeVersion
                        println "IDEA_PROJECT_LANG=" + ideaExt.project.languageLevel.level
                        println "ECLIPSE_SOURCE=" + eclipseExt.jdt.sourceCompatibility
                        println "ECLIPSE_TARGET=" + eclipseExt.jdt.targetCompatibility
                    }
                }
                """.formatted(pluginJarPath));

        BuildResult result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("verifyIdeModels")
                .build();

        assertEquals(TaskOutcome.SUCCESS, result.task(":verifyIdeModels").getOutcome());
        String out = result.getOutput();
        assertTrue(out.contains("IDEA_MODULE_LANG=JDK_21"), out);
        assertTrue(out.contains("IDEA_MODULE_TARGET=1.8"), out);
        assertTrue(out.contains("IDEA_PROJECT_LANG=JDK_21"), out);
        assertTrue(out.contains("ECLIPSE_SOURCE=21"), out);
        assertTrue(out.contains("ECLIPSE_TARGET=1.8"), out);
    }

    @Test
    void supportsExplicitIdeLanguageLevelOverrideAndOptOut() throws Exception {
        String pluginJarPath = System.getProperty("jabel.plugin.jar").replace("\\", "/");

        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'ide-override-consumer'\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'java'
                    id 'net.morphismmc.jabel'
                }

                dependencies {
                    jabelCompilerPlugin files('%s')
                }

                jabel {
                    ideLanguageLevel = 25
                }

                tasks.register('verifyOverride') {
                    doLast {
                        def ideaExt = project.extensions.getByType(org.gradle.plugins.ide.idea.model.IdeaModel)
                        println "OVERRIDE_LANG=" + ideaExt.module.languageLevel.level
                        println "OVERRIDE_TARGET=" + ideaExt.module.targetBytecodeVersion
                    }
                }
                """.formatted(pluginJarPath));

        BuildResult overrideResult = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("verifyOverride")
                .build();

        assertTrue(overrideResult.getOutput().contains("OVERRIDE_LANG=JDK_25"), overrideResult.getOutput());
        assertTrue(overrideResult.getOutput().contains("OVERRIDE_TARGET=1.8"), overrideResult.getOutput());

        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'java'
                    id 'net.morphismmc.jabel'
                }

                dependencies {
                    jabelCompilerPlugin files('%s')
                }

                jabel {
                    configureIde = false
                }

                tasks.register('verifyOptOut') {
                    doLast {
                        println "HAS_IDEA=" + project.plugins.hasPlugin('idea')
                    }
                }
                """.formatted(pluginJarPath));

        BuildResult optOutResult = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("verifyOptOut")
                .build();

        assertTrue(optOutResult.getOutput().contains("HAS_IDEA=false"), optOutResult.getOutput());
    }
}
