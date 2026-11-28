import org.gradle.api.DefaultTask
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.WriteProperties
import org.gradle.process.CommandLineArgumentProvider

plugins {
    id("jabel.java-conventions")
    id("jabel.publishing-conventions")
}

description = "Maven plugin and lifecycle extension automating Jabel compiler configuration."

dependencies {
    compileOnly(libs.maven.plugin.api)
    compileOnly(libs.maven.core)
    compileOnly(libs.maven.plugin.annotations)
    compileOnly(libs.plexus.utils)
    compileOnly(libs.javax.inject)

    testImplementation(libs.maven.plugin.api)
    testImplementation(libs.maven.core)
    testImplementation(libs.maven.plugin.annotations)
    testImplementation(libs.plexus.utils)
    testImplementation(libs.javax.inject)
}

val jabelPluginJar = configurations.create("jabelPluginJar") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    jabelPluginJar(project(path = ":jabel-javac-plugin", configuration = "jabelShadedPlugin"))
}

class JabelPluginJarArgumentProvider(
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val pluginJar: FileCollection
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> =
        listOf("-Djabel.plugin.jar=${pluginJar.singleFile.absolutePath}")
}

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(JabelPluginJarArgumentProvider(jabelPluginJar))
}

val generateMavenPluginProperties = tasks.register<WriteProperties>("generateMavenPluginProperties") {
    destinationFile.set(layout.buildDirectory.file("generated/jabel-maven-props/jabel-maven-plugin.properties"))
    property("groupId", project.group.toString())
    property("artifactId", project.name)
    property("version", project.version.toString())
}

abstract class GenerateMavenPluginDescriptorTask : DefaultTask() {
    @get:Input
    abstract val groupId: Property<String>

    @get:Input
    abstract val artifactId: Property<String>

    @get:Input
    abstract val version: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val out = outputFile.get().asFile
        out.parentFile.mkdirs()
        out.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <plugin>
              <name>Jabel Maven Plugin</name>
              <description>Automatically configures maven-compiler-plugin for Jabel Java 9-25 to Java 8 compilation.</description>
              <groupId>${groupId.get()}</groupId>
              <artifactId>${artifactId.get()}</artifactId>
              <version>${version.get()}</version>
              <goalPrefix>jabel</goalPrefix>
              <isolatedRealm>false</isolatedRealm>
              <inheritedByDefault>true</inheritedByDefault>
              <mojos>
                <mojo>
                  <goal>configure</goal>
                  <description>Configures maven-compiler-plugin with fork, --release 8, --add-opens, -Xplugin:jabel, and jabel-javac-plugin.</description>
                  <requiresProject>true</requiresProject>
                  <threadSafe>true</threadSafe>
                  <phase>initialize</phase>
                  <implementation>net.morphismmc.jabel.maven.JabelConfigureMojo</implementation>
                  <language>java</language>
                  <instantiationStrategy>per-lookup</instantiationStrategy>
                  <executionStrategy>once-per-session</executionStrategy>
                  <parameters>
                    <parameter><name>enabled</name><type>boolean</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>disabledModules</name><type>java.util.List</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>keepSealedMetadata</name><type>boolean</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>debug</name><type>boolean</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>configureRelease8</name><type>boolean</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>includeTests</name><type>boolean</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>pluginGroupId</name><type>java.lang.String</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>pluginArtifactId</name><type>java.lang.String</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>pluginVersion</name><type>java.lang.String</type><required>false</required><editable>true</editable></parameter>
                    <parameter><name>project</name><type>org.apache.maven.project.MavenProject</type><required>true</required><editable>false</editable></parameter>
                  </parameters>
                  <configuration>
                    <enabled implementation="boolean" default-value="true">${'$'}{jabel.enabled}</enabled>
                    <keepSealedMetadata implementation="boolean" default-value="false">${'$'}{jabel.keepSealedMetadata}</keepSealedMetadata>
                    <debug implementation="boolean" default-value="false">${'$'}{jabel.debug}</debug>
                    <configureRelease8 implementation="boolean" default-value="true">${'$'}{jabel.configureRelease8}</configureRelease8>
                    <includeTests implementation="boolean" default-value="false">${'$'}{jabel.includeTests}</includeTests>
                    <pluginGroupId implementation="java.lang.String" default-value="${groupId.get()}"/>
                    <pluginArtifactId implementation="java.lang.String" default-value="jabel-javac-plugin"/>
                    <pluginVersion implementation="java.lang.String" default-value="${version.get()}"/>
                    <project implementation="org.apache.maven.project.MavenProject" default-value="${'$'}{project}"/>
                  </configuration>
                </mojo>
              </mojos>
              <dependencies/>
            </plugin>
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )
    }
}

val generateMavenPluginDescriptor = tasks.register<GenerateMavenPluginDescriptorTask>("generateMavenPluginDescriptor") {
    groupId.set(project.group.toString())
    artifactId.set(project.name)
    version.set(project.version.toString())
    outputFile.set(layout.buildDirectory.file("generated/jabel-maven-descriptor/META-INF/maven/plugin.xml"))
}

tasks.processResources {
    from(generateMavenPluginProperties)
    into("META-INF/maven") {
        from(generateMavenPluginDescriptor)
    }
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
            pom {
                packaging = "maven-plugin"
            }
        }
    }
}
