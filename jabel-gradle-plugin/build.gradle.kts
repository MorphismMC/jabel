import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.WriteProperties
import org.gradle.process.CommandLineArgumentProvider

plugins {
    id("jabel.java-conventions")
    id("jabel.publishing-conventions")
    `java-gradle-plugin`
}

gradlePlugin {
    plugins {
        register("jabel") {
            id = "net.morphismmc.jabel"
            implementationClass = "net.morphismmc.jabel.gradle.JabelGradlePlugin"
            displayName = "Jabel Compiler Plugin"
            description = "Compile modern Java 9-25 syntax down to Java 8 bytecode."
        }
    }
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

val generatePluginProperties = tasks.register<WriteProperties>("generatePluginProperties") {
    destinationFile.set(layout.buildDirectory.file("generated/jabel-props/jabel-gradle-plugin.properties"))
    property("version", project.version.toString())
}

tasks.processResources {
    from(generatePluginProperties)
}
