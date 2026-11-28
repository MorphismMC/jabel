package net.morphismmc.jabel.maven;

import org.apache.maven.AbstractMavenLifecycleParticipant;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import javax.inject.Named;
import javax.inject.Singleton;
import java.util.List;

/**
 * Maven lifecycle extension that automatically configures {@code maven-compiler-plugin}
 * after projects are read (when {@code jabel-maven-plugin} is declared with {@code <extensions>true</extensions>}
 * or registered in {@code .mvn/extensions.xml}).
 */
@Named("jabel")
@Singleton
public final class JabelMavenLifecycleParticipant extends AbstractMavenLifecycleParticipant {

    @Override
    public void afterProjectsRead(MavenSession session) {
        if (session == null) {
            return;
        }
        List<MavenProject> projects = session.getProjects();
        if (projects == null) {
            return;
        }
        for (MavenProject project : projects) {
            JabelMavenConfig config = resolveConfigForProject(project);
            MavenCompilerConfigurator.configureProject(project, config, null);
        }
    }

    private static JabelMavenConfig resolveConfigForProject(MavenProject project) {
        if (project.getBuild() == null || project.getBuild().getPlugins() == null) {
            return JabelMavenConfig.defaults();
        }
        for (Plugin plugin : project.getBuild().getPlugins()) {
            if (JabelMavenConfig.DEFAULT_MAVEN_PLUGIN_ARTIFACT_ID.equals(plugin.getArtifactId())) {
                Object rawConfig = plugin.getConfiguration();
                if (rawConfig instanceof Xpp3Dom dom) {
                    return JabelMavenConfig.fromDom(dom);
                }
                return JabelMavenConfig.defaults();
            }
        }
        return JabelMavenConfig.defaults();
    }
}
