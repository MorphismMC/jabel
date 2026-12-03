import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
    alias(libs.plugins.shadow)
    alias(libs.plugins.spotless)
    alias(libs.plugins.openjavaformat)
    alias(libs.plugins.errorprone)
    alias(libs.plugins.vanniktech.maven.publish)
}

group = providers.gradleProperty("jabel.group").get()
description = "Jabel - use modern Java 9-25 syntax when targeting Java 8."

// jabel.version declares the release target (managed by Release Please on release PRs).
// The effective version is derived from git state so development builds never
// need a post-release version-bump commit:
//   -Pjabel.version=X.Y.Z    -> X.Y.Z verbatim (the release pipeline pins it)
//   HEAD tagged vX.Y.Z       -> X.Y.Z
//   tag v{declared} absent   -> {declared}-SNAPSHOT (a release is still pending)
//   latest tag vX.Y.Z-<pre>  -> X.Y.Z-SNAPSHOT (prerelease series still open)
//   latest tag vX.Y.Z        -> X.Y.<Z+1>-SNAPSHOT
// `git describe --abbrev=0` is deliberate: its output only changes when a new
// tag lands, so routine commits don't churn the configuration-cache fingerprint.
fun gitOutput(vararg args: String): String? = runCatching {
    val exec = providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true
    }
    if (exec.result.get().exitValue == 0) {
        exec.standardOutput.asText.get().trim().ifEmpty { null }
    } else {
        null
    }
}.getOrNull()

val declaredVersion = providers.gradleProperty("jabel.version").get().removeSuffix("-SNAPSHOT")

version = gradle.startParameter.projectProperties["jabel.version"]
    ?.trim()?.removePrefix("v")?.ifEmpty { null }
    ?: gitOutput("describe", "--tags", "--exact-match", "--match", "v[0-9]*")?.removePrefix("v")
    ?: (
        if (gitOutput("rev-parse", "-q", "--verify", "refs/tags/v$declaredVersion") == null) {
            declaredVersion
        } else {
            gitOutput("describe", "--tags", "--abbrev=0", "--match", "v[0-9]*")
                ?.let { Regex("""v(\d+)\.(\d+)\.(\d+)(?:-(.+))?""").matchEntire(it) }
                ?.let { match ->
                    if (match.groupValues[4].isEmpty()) {
                        "${match.groupValues[1]}.${match.groupValues[2]}.${match.groupValues[3].toInt() + 1}"
                    } else {
                        "${match.groupValues[1]}.${match.groupValues[2]}.${match.groupValues[3]}"
                    }
                }
                ?: declaredVersion
        } + "-SNAPSHOT"
    )

// The root project IS the artifact — pin names so the published coordinate
// stays net.morphismmc:jabel.
base {
    archivesName.set("jabel")
}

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
    options.release.set(17)
    options.encoding = "UTF-8"
    options.errorprone {
        option("NullAway:AnnotatedPackages", "net.morphismmc.jabel")
    }
}

dependencies {
    implementation(libs.asm)
    implementation(libs.asm.commons)
    implementation(libs.reflect)

    compileOnly(libs.jspecify)
    compileOnly(libs.jetbrains.annotations)

    errorprone(libs.error.prone.core)
    errorprone(libs.nullaway)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// --add-opens flags passed to root test JVMs (kept in sync with JavacInternals.REQUIRED_ADD_OPENS).
val jabelAddOpens = listOf(
    "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED"
)

tasks.shadowJar {
    archiveClassifier.set("")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    relocate("org.objectweb.asm", "net.morphismmc.jabel.shaded.asm")
    relocate("net.lenni0451", "net.morphismmc.jabel.shaded.lenni0451")
    mergeServiceFiles()
    // Reflect ships per-JDK implementations under META-INF/versions —
    // without this attribute the runtime ignores them and opens become no-ops.
    manifest {
        attributes("Multi-Release" to "true")
    }
    // Keeps Reflect's META-INF/versions impls transitively via Modules — if a
    // future Reflect bump regresses flag-less opens, check minimization first.
    minimize()
}

tasks.jar {
    archiveClassifier.set("unshaded")
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}

val jabelShadedPlugin = configurations.create("jabelShadedPlugin") {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.SHADOWED))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 17)
    }
    outgoing {
        capability("${project.group}:jabel-shaded-plugin:${project.version}")
        artifact(tasks.shadowJar)
    }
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

tasks.named<JavaCompile>("compileTestJava") {
    // Prevent javac from falling back to compileClasspath when searching for Plugin services
    options.annotationProcessorPath = files(prepareEmptyProcDir)
    // NullAway covers main sources; test harness code stays unannotated.
    options.errorprone.enabled.set(false)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs(jabelAddOpens)
}

tasks.named<Test>("test") {
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(25))
    })
}

val testJdk17 = tasks.register<Test>("testJdk17") {
    description = "Runs compiler contract & bytecode auditor tests on JDK 17."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    val testSourceSet = sourceSets.test.get()
    testClassesDirs = testSourceSet.output.classesDirs
    classpath = testSourceSet.runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(17))
    })
}

val testJdk21 = tasks.register<Test>("testJdk21") {
    description = "Runs compiler contract & bytecode auditor tests on JDK 21."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    val testSourceSet = sourceSets.test.get()
    testClassesDirs = testSourceSet.output.classesDirs
    classpath = testSourceSet.runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
    })
}

val testJdkMatrix = tasks.register("testJdkMatrix") {
    description = "Runs compiler contract tests across JDK 17, JDK 21, and JDK 25."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    dependsOn(testJdk17, testJdk21, tasks.named("test"))
}

tasks.check {
    dependsOn(testJdk17, testJdk21)
}

// Uses the base variant so the default java-library thin JAR & transitive
// dependencies are not auto-published; Jabel ships a single self-contained
// shaded JAR with zero runtime dependencies in its POM.
mavenPublishing {
    coordinates(group.toString(), "jabel", version.toString())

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
        name.set("Jabel")
        description.set(project.description)
        url.set("https://github.com/morphismx/jabel")
        licenses {
            license {
                name.set("Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                distribution.set("repo")
            }
        }
        scm {
            url.set("https://github.com/morphismx/jabel/")
            connection.set("scm:git:git://github.com/morphismx/jabel.git")
            developerConnection.set("scm:git:ssh://git@github.com/morphismx/jabel.git")
        }
        developers {
            developer {
                id.set("morphismx")
                name.set("MorphismX")
                url.set("https://github.com/morphismx")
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
