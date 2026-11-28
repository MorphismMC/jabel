package net.morphismmc.jabel.gradle;

import org.gradle.api.JavaVersion;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.plugins.ide.eclipse.EclipsePlugin;
import org.gradle.plugins.ide.eclipse.model.EclipseModel;
import org.gradle.plugins.ide.idea.IdeaPlugin;
import org.gradle.plugins.ide.idea.model.IdeaLanguageLevel;
import org.gradle.plugins.ide.idea.model.IdeaModel;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/**
 * Gradle plugin that automatically configures {@code jabel-javac-plugin}, compiler process forking,
 * the required {@code --add-opens} flags for JDK 17/21/25, {@code --release 8}, and {@code -Xplugin:jabel} options.
 */
public final class JabelGradlePlugin implements Plugin<Project> {

    public static final String CONFIGURATION_NAME = "jabelCompilerPlugin";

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

    @Override
    public void apply(Project project) {
        JabelExtension ext = project.getExtensions().create("jabel", JabelExtension.class);
        ext.getEnabled().convention(true);
        ext.getKeepSealedMetadata().convention(false);
        ext.getDebug().convention(false);
        ext.getConfigureRelease8().convention(true);
        ext.getIncludeTests().convention(false);
        ext.getConfigureIde().convention(true);
        ext.getPluginCoordinates().convention("net.morphismmc:jabel-javac-plugin:" + loadPluginVersion());

        Configuration jabelConfig = project.getConfigurations().create(CONFIGURATION_NAME, cfg -> {
            cfg.setCanBeConsumed(false);
            cfg.setCanBeResolved(true);
            cfg.defaultDependencies(deps -> deps.add(project.getDependencies().create(ext.getPluginCoordinates().get())));
        });

        project.getPlugins().withType(JavaPlugin.class, javaPlugin -> {
            project.getConfigurations().named(JavaPlugin.ANNOTATION_PROCESSOR_CONFIGURATION_NAME)
                    .configure(ap -> ap.extendsFrom(jabelConfig));

            project.getTasks().named(JavaPlugin.COMPILE_JAVA_TASK_NAME, JavaCompile.class,
                    task -> attachProviders(task, ext));

            project.afterEvaluate(p -> {
                if (!Boolean.TRUE.equals(ext.getEnabled().get())) {
                    return;
                }
                p.getTasks().named(JavaPlugin.COMPILE_JAVA_TASK_NAME, JavaCompile.class,
                        task -> applyTaskOptions(task, ext));

                if (Boolean.TRUE.equals(ext.getIncludeTests().get())) {
                    p.getConfigurations().named(JavaPlugin.TEST_ANNOTATION_PROCESSOR_CONFIGURATION_NAME)
                            .configure(tap -> tap.extendsFrom(jabelConfig));
                    p.getTasks().named(JavaPlugin.COMPILE_TEST_JAVA_TASK_NAME, JavaCompile.class, task -> {
                        attachProviders(task, ext);
                        applyTaskOptions(task, ext);
                    });
                }

                if (Boolean.TRUE.equals(ext.getConfigureIde().get())) {
                    configureIdeSupport(p, ext);
                }
            });
        });
    }

    private static void configureIdeSupport(Project project, JabelExtension ext) {
        int resolvedLevel = resolveIdeLanguageLevel(project, ext);
        JavaVersion ideJavaVersion = JavaVersion.toVersion(resolvedLevel);
        IdeaLanguageLevel ideaLevel = new IdeaLanguageLevel(ideJavaVersion);
        boolean release8 = Boolean.TRUE.equals(ext.getConfigureRelease8().get());

        project.getPluginManager().apply(IdeaPlugin.class);
        IdeaModel idea = project.getExtensions().findByType(IdeaModel.class);
        if (idea != null) {
            if (idea.getModule() != null) {
                idea.getModule().setLanguageLevel(ideaLevel);
                if (release8) {
                    idea.getModule().setTargetBytecodeVersion(JavaVersion.VERSION_1_8);
                }
            }
            if (idea.getProject() != null) {
                idea.getProject().setLanguageLevel(ideaLevel);
                if (release8) {
                    idea.getProject().setTargetBytecodeVersion(JavaVersion.VERSION_1_8);
                }
            }
        }

        project.getPlugins().withType(EclipsePlugin.class, eclipsePlugin -> {
            EclipseModel eclipse = project.getExtensions().findByType(EclipseModel.class);
            if (eclipse != null && eclipse.getJdt() != null) {
                eclipse.getJdt().setSourceCompatibility(ideJavaVersion);
                if (release8) {
                    eclipse.getJdt().setTargetCompatibility(JavaVersion.VERSION_1_8);
                }
            }
        });
    }

    private static int resolveIdeLanguageLevel(Project project, JabelExtension ext) {
        if (ext.getIdeLanguageLevel().isPresent()) {
            return ext.getIdeLanguageLevel().get();
        }
        JavaPluginExtension javaExt = project.getExtensions().findByType(JavaPluginExtension.class);
        if (javaExt != null && javaExt.getToolchain().getLanguageVersion().isPresent()) {
            JavaLanguageVersion toolchainVersion = javaExt.getToolchain().getLanguageVersion().get();
            return toolchainVersion.asInt();
        }
        return Integer.parseInt(JavaVersion.current().getMajorVersion());
    }

    private static void applyTaskOptions(JavaCompile task, JabelExtension ext) {
        task.getOptions().setFork(true);
        if (Boolean.TRUE.equals(ext.getConfigureRelease8().get())
                && !task.getOptions().getRelease().isPresent()) {
            task.getOptions().getRelease().set(8);
        }
    }

    private static void attachProviders(JavaCompile task, JabelExtension ext) {
        task.getOptions().getForkOptions().getJvmArgumentProviders().add(() -> {
            if (!Boolean.TRUE.equals(ext.getEnabled().get())) {
                return List.of();
            }
            return REQUIRED_ADD_OPENS;
        });

        task.getOptions().getCompilerArgumentProviders().add(() -> {
            if (!Boolean.TRUE.equals(ext.getEnabled().get())) {
                return List.of();
            }
            List<String> opts = new ArrayList<>();
            Set<String> disabled = ext.getDisabledModules().get();
            if (!disabled.isEmpty()) {
                opts.add("disable=" + String.join(",", disabled));
            }
            if (Boolean.TRUE.equals(ext.getKeepSealedMetadata().get())) {
                opts.add("keep-sealed-metadata");
            }
            if (Boolean.TRUE.equals(ext.getDebug().get())) {
                opts.add("debug");
            }
            if (opts.isEmpty()) {
                return List.of();
            }
            return List.of("-Xplugin:jabel " + String.join(" ", opts));
        });
    }

    private static String loadPluginVersion() {
        try (InputStream in = JabelGradlePlugin.class.getResourceAsStream("/jabel-gradle-plugin.properties")) {
            if (in != null) {
                Properties props = new Properties();
                props.load(in);
                String version = props.getProperty("version");
                if (version != null && !version.isBlank()) {
                    return version;
                }
            }
        } catch (IOException ignored) {
        }
        return "2.0.0-SNAPSHOT";
    }
}
