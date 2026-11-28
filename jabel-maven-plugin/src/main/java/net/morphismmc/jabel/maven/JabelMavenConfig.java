package net.morphismmc.jabel.maven;

import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

/**
 * Configuration model for {@code jabel-maven-plugin}, populated from either Mojo parameters
 * or {@code Xpp3Dom} plugin configuration.
 */
public final class JabelMavenConfig {

    public static final String DEFAULT_PLUGIN_GROUP_ID = "net.morphismmc";
    public static final String DEFAULT_PLUGIN_ARTIFACT_ID = "jabel-javac-plugin";
    public static final String DEFAULT_MAVEN_PLUGIN_ARTIFACT_ID = "jabel-maven-plugin";
    public static final String DEFAULT_VERSION = loadDefaultVersion();

    private final boolean enabled;
    private final Set<String> disabledModules;
    private final boolean keepSealedMetadata;
    private final boolean debug;
    private final boolean configureRelease8;
    private final boolean includeTests;
    private final String pluginGroupId;
    private final String pluginArtifactId;
    private final String pluginVersion;

    public JabelMavenConfig(
            boolean enabled,
            Set<String> disabledModules,
            boolean keepSealedMetadata,
            boolean debug,
            boolean configureRelease8,
            boolean includeTests,
            String pluginGroupId,
            String pluginArtifactId,
            String pluginVersion
    ) {
        this.enabled = enabled;
        this.disabledModules = disabledModules == null || disabledModules.isEmpty()
                ? Set.of()
                : Collections.unmodifiableSet(new LinkedHashSet<>(disabledModules));
        this.keepSealedMetadata = keepSealedMetadata;
        this.debug = debug;
        this.configureRelease8 = configureRelease8;
        this.includeTests = includeTests;
        this.pluginGroupId = nonBlankOrDefault(pluginGroupId, DEFAULT_PLUGIN_GROUP_ID);
        this.pluginArtifactId = nonBlankOrDefault(pluginArtifactId, DEFAULT_PLUGIN_ARTIFACT_ID);
        this.pluginVersion = nonBlankOrDefault(pluginVersion, DEFAULT_VERSION);
    }

    public static JabelMavenConfig defaults() {
        return new JabelMavenConfig(
                true,
                Set.of(),
                false,
                false,
                true,
                false,
                DEFAULT_PLUGIN_GROUP_ID,
                DEFAULT_PLUGIN_ARTIFACT_ID,
                DEFAULT_VERSION
        );
    }

    public static JabelMavenConfig fromDom(Xpp3Dom configuration) {
        if (configuration == null) {
            return defaults();
        }
        boolean enabled = readBoolean(configuration, "enabled", true);
        Set<String> disabled = readDisabledModules(configuration.getChild("disabledModules"));
        boolean keepSealedMetadata = readBoolean(configuration, "keepSealedMetadata", false);
        boolean debug = readBoolean(configuration, "debug", false);
        boolean configureRelease8 = readBoolean(configuration, "configureRelease8", true);
        boolean includeTests = readBoolean(configuration, "includeTests", false);
        String groupId = readString(configuration, "pluginGroupId", DEFAULT_PLUGIN_GROUP_ID);
        String artifactId = readString(configuration, "pluginArtifactId", DEFAULT_PLUGIN_ARTIFACT_ID);
        String version = readString(configuration, "pluginVersion", DEFAULT_VERSION);
        return new JabelMavenConfig(
                enabled,
                disabled,
                keepSealedMetadata,
                debug,
                configureRelease8,
                includeTests,
                groupId,
                artifactId,
                version
        );
    }

    public boolean enabled() {
        return enabled;
    }

    public Set<String> disabledModules() {
        return disabledModules;
    }

    public boolean keepSealedMetadata() {
        return keepSealedMetadata;
    }

    public boolean debug() {
        return debug;
    }

    public boolean configureRelease8() {
        return configureRelease8;
    }

    public boolean includeTests() {
        return includeTests;
    }

    public String pluginGroupId() {
        return pluginGroupId;
    }

    public String pluginArtifactId() {
        return pluginArtifactId;
    }

    public String pluginVersion() {
        return pluginVersion;
    }

    /**
     * Returns {@code -Xplugin:jabel ...} when optional flags are configured, or {@code null} when
     * auto-discovery defaults suffice.
     */
    public String buildXPluginArg() {
        List<String> opts = new ArrayList<>();
        if (!disabledModules.isEmpty()) {
            opts.add("disable=" + String.join(",", disabledModules));
        }
        if (keepSealedMetadata) {
            opts.add("keep-sealed-metadata");
        }
        if (debug) {
            opts.add("debug");
        }
        if (opts.isEmpty()) {
            return null;
        }
        return "-Xplugin:jabel " + String.join(" ", opts);
    }

    private static boolean readBoolean(Xpp3Dom dom, String childName, boolean defaultValue) {
        Xpp3Dom child = dom.getChild(childName);
        if (child == null || child.getValue() == null || child.getValue().isBlank()) {
            return defaultValue;
        }
        return Boolean.parseBoolean(child.getValue().trim());
    }

    private static String readString(Xpp3Dom dom, String childName, String defaultValue) {
        Xpp3Dom child = dom.getChild(childName);
        if (child == null || child.getValue() == null || child.getValue().isBlank()) {
            return defaultValue;
        }
        return child.getValue().trim();
    }

    private static Set<String> readDisabledModules(Xpp3Dom node) {
        if (node == null) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (Xpp3Dom child : node.getChildren()) {
            String value = child.getValue();
            if (value != null && !value.isBlank()) {
                for (String token : value.split(",")) {
                    String trimmed = token.trim();
                    if (!trimmed.isEmpty()) {
                        result.add(trimmed);
                    }
                }
            }
        }
        if (node.getChildCount() == 0 && node.getValue() != null && !node.getValue().isBlank()) {
            for (String token : node.getValue().split(",")) {
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    result.add(trimmed);
                }
            }
        }
        return result;
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }

    private static String loadDefaultVersion() {
        try (InputStream in = JabelMavenConfig.class.getResourceAsStream("/jabel-maven-plugin.properties")) {
            if (in != null) {
                Properties props = new Properties();
                props.load(in);
                String version = props.getProperty("version");
                if (version != null && !version.isBlank()) {
                    return version.trim();
                }
            }
        } catch (IOException ignored) {
        }
        return "2.0.0-SNAPSHOT";
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof JabelMavenConfig other)) {
            return false;
        }
        return enabled == other.enabled
                && keepSealedMetadata == other.keepSealedMetadata
                && debug == other.debug
                && configureRelease8 == other.configureRelease8
                && includeTests == other.includeTests
                && Objects.equals(disabledModules, other.disabledModules)
                && Objects.equals(pluginGroupId, other.pluginGroupId)
                && Objects.equals(pluginArtifactId, other.pluginArtifactId)
                && Objects.equals(pluginVersion, other.pluginVersion);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                enabled,
                disabledModules,
                keepSealedMetadata,
                debug,
                configureRelease8,
                includeTests,
                pluginGroupId,
                pluginArtifactId,
                pluginVersion
        );
    }
}
