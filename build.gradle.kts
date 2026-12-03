import java.io.ByteArrayOutputStream
import java.io.OutputStream
import javax.inject.Inject
import net.ltgt.gradle.errorprone.errorprone

plugins {
    java
    alias(libs.plugins.shadow)
    alias(libs.plugins.spotless)
    alias(libs.plugins.openjavaformat)
    alias(libs.plugins.errorprone)
    alias(libs.plugins.vanniktech.maven.publish)
}

group = providers.gradleProperty("jabel.group").get()
description = "Jabel - use modern Java 9-25 syntax when targeting Java 8."

// jabel.version declares the release target (managed by Release Please on release PRs).
// The effective version is derived from git state via a ValueSource so development builds
// never need a post-release version-bump commit and routine commits never churn the
// configuration-cache fingerprint:
//   -Pjabel.version=X.Y.Z    -> X.Y.Z verbatim (the release pipeline pins it)
//   HEAD tagged vX.Y.Z       -> X.Y.Z
//   tag v{declared} absent   -> {declared}-SNAPSHOT (a release is still pending)
//   latest tag vX.Y.Z-<pre>  -> X.Y.Z-SNAPSHOT (prerelease series still open)
//   latest tag vX.Y.Z        -> X.Y.<Z+1>-SNAPSHOT
abstract class GitVersionValueSource : ValueSource<String, GitVersionValueSource.Params> {
    interface Params : ValueSourceParameters {
        val declaredVersion: Property<String>
        val workingDir: DirectoryProperty
    }

    @get:Inject
    abstract val execOperations: ExecOperations

    override fun obtain(): String {
        val declared = parameters.declaredVersion.get()
        val described = runGit("describe", "--tags", "--long", "--match", "v[0-9]*")
            ?: return "$declared-SNAPSHOT"
        val describeMatch = Regex("""^(.+)-(\d+)-g[0-9a-f]+$""").matchEntire(described)
            ?: return "$declared-SNAPSHOT"
        val latestTag = describeMatch.groupValues[1]
        if (describeMatch.groupValues[2] == "0") {
            return latestTag.removePrefix("v")
        }
        if (latestTag != "v$declared" && runGit("rev-parse", "-q", "--verify", "refs/tags/v$declared") == null) {
            return "$declared-SNAPSHOT"
        }
        val tagMatch = Regex("""v(\d+)\.(\d+)\.(\d+)(?:-(.+))?""").matchEntire(latestTag)
        val nextBase = when {
            tagMatch == null -> declared
            tagMatch.groupValues[4].isEmpty() ->
                "${tagMatch.groupValues[1]}.${tagMatch.groupValues[2]}.${tagMatch.groupValues[3].toInt() + 1}"
            else -> "${tagMatch.groupValues[1]}.${tagMatch.groupValues[2]}.${tagMatch.groupValues[3]}"
        }
        return "$nextBase-SNAPSHOT"
    }

    private fun runGit(vararg args: String): String? = runCatching {
        val stdout = ByteArrayOutputStream()
        val result = execOperations.exec {
            workingDir = parameters.workingDir.get().asFile
            commandLine("git", *args)
            standardOutput = stdout
            errorOutput = OutputStream.nullOutputStream()
            isIgnoreExitValue = true
        }
        if (result.exitValue == 0) stdout.toString(Charsets.UTF_8).trim().ifEmpty { null } else null
    }.getOrNull()
}

val declaredVersion = providers.gradleProperty("jabel.version").get().removeSuffix("-SNAPSHOT")

version = gradle.startParameter.projectProperties["jabel.version"]
    ?.trim()?.removePrefix("v")?.ifEmpty { null }
    ?: providers.of(GitVersionValueSource::class.java) {
        parameters.declaredVersion = declaredVersion
        parameters.workingDir = layout.projectDirectory
    }.get()

java {
    withSourcesJar()
    withJavadocJar()
}

// Byte-identical archives across runs so release SHA-256 checksums are reproducible.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
}

tasks.compileJava {
    options.errorprone {
        option("NullAway:AnnotatedPackages", "net.morphismmc.jabel")
    }
}

dependencies {
    implementation(libs.asm)
    implementation(libs.reflect)

    compileOnly(libs.jspecify)
    compileOnly(libs.jetbrains.annotations)

    errorprone(libs.error.prone.core)
    errorprone(libs.nullaway)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.shadowJar {
    archiveClassifier = ""
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    relocate("org.objectweb.asm", "net.morphismmc.jabel.shaded.asm")
    relocate("net.lenni0451", "net.morphismmc.jabel.shaded.lenni0451")
    mergeServiceFiles()
    // Reflect ships per-JDK implementations under META-INF/versions —
    // without this attribute the runtime ignores them and trusted-lookup bypasses fail.
    manifest {
        attributes("Multi-Release" to "true")
    }
    // Restrict minimize() class scanning to main sources so shadowJar does not
    // depend on compileTestJava or re-run when only unit tests change.
    sourceSetsClassesDirs.setFrom(sourceSets.main.map { it.output.classesDirs })
    // Keeps Reflect's META-INF/versions impls transitively — if a future
    // Reflect bump regresses flag-less javac access, check minimization first.
    minimize()
}

tasks.jar {
    archiveClassifier = "unshaded"
}

val prepareEmptyProcDir = tasks.register("prepareEmptyProcDir") {
    val emptyProcDir = layout.buildDirectory.dir("empty-proc")
    outputs.dir(emptyProcDir)
    doLast {
        emptyProcDir.get().asFile.mkdirs()
    }
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).addBooleanOption("Xdoclint:none", true)
}

tasks.compileTestJava {
    // Prevent javac from falling back to compileClasspath when searching for Plugin services
    options.annotationProcessorPath = files(prepareEmptyProcDir)
    // NullAway covers main sources; test harness code stays unannotated.
    options.errorprone.enabled = false
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.test {
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

val matrixTests = listOf(17, 21).map { jdk ->
    tasks.register<Test>("testJdk$jdk") {
        description = "Runs compiler contract & bytecode auditor tests on JDK $jdk."
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        val testSourceSet = sourceSets.test.get()
        testClassesDirs = testSourceSet.output.classesDirs
        classpath = testSourceSet.runtimeClasspath
        javaLauncher = javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(jdk)
        }
    }
}

tasks.register("testJdkMatrix") {
    description = "Runs compiler contract tests across JDK 17, JDK 21, and JDK 25."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    dependsOn(matrixTests, tasks.test)
}

tasks.check {
    dependsOn(matrixTests)
}

// Uses the base variant so the default thin JAR & transitive dependencies are
// not auto-published; Jabel ships a single self-contained shaded JAR with zero
// runtime dependencies in its POM.
mavenPublishing {
    // Publishes via Sonatype Central Portal (credentials via ORG_GRADLE_PROJECT_mavenCentralUsername/Password).
    // Use `publishToMavenCentral` to stage/validate, or `publishAndReleaseToMavenCentral` to auto-release.
    publishToMavenCentral()

    // Activate GPG signing when credentials are supplied (e.g. ORG_GRADLE_PROJECT_signingInMemoryKey* in CI),
    // while keeping local `publishToMavenLocal` builds working without keys.
    val hasSigningCredentials = listOf(
        "signingInMemoryKey",
        "signing.keyId",
        "signing.secretKeyRingFile",
        "signing.gnupg.keyName",
    ).any { providers.gradleProperty(it).orNull?.isNotBlank() == true }
    if (hasSigningCredentials) {
        signAllPublications()
    }

    pom {
        name = "Jabel"
        description = project.description
        url = "https://github.com/morphismx/jabel"
        licenses {
            license {
                name = "Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                distribution = "repo"
            }
        }
        scm {
            url = "https://github.com/morphismx/jabel/"
            connection = "scm:git:git://github.com/morphismx/jabel.git"
            developerConnection = "scm:git:ssh://git@github.com/morphismx/jabel.git"
        }
        developers {
            developer {
                id = "morphismx"
                name = "MorphismX"
                url = "https://github.com/morphismx"
            }
        }
    }
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifact(tasks.shadowJar)
            artifact(tasks.named("sourcesJar"))
            artifact(tasks.named("javadocJar"))
        }
    }

    val morphismmcMavenUrl = providers.environmentVariable("MORPHISMMC_MAVEN_URL").orNull?.trim().orEmpty()
    val morphismmcMavenName = providers.environmentVariable("MORPHISMMC_MAVEN_NAME").orNull?.trim().orEmpty()
    val morphismmcMavenToken = providers.environmentVariable("MORPHISMMC_MAVEN_TOKEN").orNull?.trim().orEmpty()
    if (morphismmcMavenUrl.isNotEmpty() && morphismmcMavenName.isNotEmpty() && morphismmcMavenToken.isNotEmpty()) {
        repositories {
            maven {
                name = "MorphismMC"
                url = uri(morphismmcMavenUrl)
                credentials {
                    username = morphismmcMavenName
                    password = morphismmcMavenToken
                }
            }
        }
    }
}
