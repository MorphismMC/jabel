package net.morphismmc.jabel.maven;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Configures {@code maven-compiler-plugin} in the {@code initialize} phase so projects that bind the
 * {@code configure} goal without {@code <extensions>true</extensions>} still receive Jabel's compiler setup.
 */
@Mojo(name = "configure", defaultPhase = LifecyclePhase.INITIALIZE, threadSafe = true)
public final class JabelConfigureMojo extends AbstractMojo {

    @Parameter(property = "jabel.enabled", defaultValue = "true")
    private boolean enabled = true;

    @Parameter(property = "jabel.disabledModules")
    private List<String> disabledModules;

    @Parameter(property = "jabel.keepSealedMetadata", defaultValue = "false")
    private boolean keepSealedMetadata;

    @Parameter(property = "jabel.debug", defaultValue = "false")
    private boolean debug;

    @Parameter(property = "jabel.configureRelease8", defaultValue = "true")
    private boolean configureRelease8 = true;

    @Parameter(property = "jabel.includeTests", defaultValue = "false")
    private boolean includeTests;

    @Parameter(defaultValue = JabelMavenConfig.DEFAULT_PLUGIN_GROUP_ID)
    private String pluginGroupId = JabelMavenConfig.DEFAULT_PLUGIN_GROUP_ID;

    @Parameter(defaultValue = JabelMavenConfig.DEFAULT_PLUGIN_ARTIFACT_ID)
    private String pluginArtifactId = JabelMavenConfig.DEFAULT_PLUGIN_ARTIFACT_ID;

    @Parameter
    private String pluginVersion = JabelMavenConfig.DEFAULT_VERSION;

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Override
    public void execute() {
        Set<String> disabled = new LinkedHashSet<>();
        if (disabledModules != null) {
            for (String item : disabledModules) {
                if (item != null && !item.isBlank()) {
                    for (String token : item.split(",")) {
                        String trimmed = token.trim();
                        if (!trimmed.isEmpty()) {
                            disabled.add(trimmed);
                        }
                    }
                }
            }
        }
        JabelMavenConfig config = new JabelMavenConfig(
                enabled,
                disabled,
                keepSealedMetadata,
                debug,
                configureRelease8,
                includeTests,
                pluginGroupId,
                pluginArtifactId,
                pluginVersion
        );
        MavenCompilerConfigurator.configureProject(project, config, msg -> getLog().info(msg));
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void setDisabledModules(List<String> disabledModules) {
        this.disabledModules = disabledModules;
    }

    public void setKeepSealedMetadata(boolean keepSealedMetadata) {
        this.keepSealedMetadata = keepSealedMetadata;
    }

    public void setDebug(boolean debug) {
        this.debug = debug;
    }

    public void setConfigureRelease8(boolean configureRelease8) {
        this.configureRelease8 = configureRelease8;
    }

    public void setIncludeTests(boolean includeTests) {
        this.includeTests = includeTests;
    }

    public void setPluginGroupId(String pluginGroupId) {
        this.pluginGroupId = pluginGroupId;
    }

    public void setPluginArtifactId(String pluginArtifactId) {
        this.pluginArtifactId = pluginArtifactId;
    }

    public void setPluginVersion(String pluginVersion) {
        this.pluginVersion = pluginVersion;
    }

    public void setProject(MavenProject project) {
        this.project = project;
    }
}
