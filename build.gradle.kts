import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
    `maven-publish`
    alias(libs.plugins.shadow)
    alias(libs.plugins.spotless)
    alias(libs.plugins.openjavaformat)
    alias(libs.plugins.buildconfig)
    alias(libs.plugins.errorprone)
}

group = providers.gradleProperty("jabel.group").get()
version = providers.gradleProperty("jabel.version").get()

// The root project IS the artifact — pin names so the published coordinate
// stays net.morphismmc:jabel.
base {
    archivesName.set("jabel")
}

java {
    withSourcesJar()
    withJavadocJar()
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

// Single source of the --add-opens flags preferred by Jabel at runtime:
// feeds test JVMs (jvmArgs), the example build (rootProject.extra), and the
// generated net.morphismmc.jabel.BuildConfig class consumed by JavacInternals.
val jabelAddOpens = listOf(
    "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
    "--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED"
)

// Shared with the example build (subprojects read it via rootProject.extra).
extra["jabelAddOpens"] = jabelAddOpens

buildConfig {
    packageName("net.morphismmc.jabel")
    buildConfigField(
            "java.util.List<String>",
            "REQUIRED_ADD_OPENS",
            jabelAddOpens.joinToString(", ", "java.util.List.of(", ")") { "\"$it\"" })
}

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
}

artifacts {
    add(jabelShadedPlugin.name, tasks.shadowJar)
}

val prepareEmptyProcDir = tasks.register("prepareEmptyProcDir") {
    val emptyProcDir = layout.buildDirectory.dir("empty-proc")
    outputs.dir(emptyProcDir)
    doLast {
        emptyProcDir.get().asFile.mkdirs()
    }
}

tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).addBooleanOption("-Xdoclint:none", true)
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

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            artifactId = "jabel"
            artifact(tasks.shadowJar)
            artifact(tasks.named("sourcesJar"))
            artifact(tasks.named("javadocJar"))
            pom {
                val defaultDesc = "Jabel - use modern Java 9-25 syntax when targeting Java 8."
                name.set(project.description ?: defaultDesc)
                description.set(defaultDesc)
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
                    }
                }
            }
        }
    }

    repositories {
        maven {
            name = "morphismmc"
            url = uri(
                providers.environmentVariable("GRADLE_PUBLISH_REPO_URL")
                    .orElse(providers.gradleProperty("jabel.publish.url"))
                    .orElse("https://repo.morphismmc.net/releases")
                    .get()
            )
            credentials {
                username = providers.environmentVariable("GRADLE_PUBLISH_MAVEN_USER")
                    .orElse(providers.gradleProperty("jabel.publish.user"))
                    .orElse("ci-deploy")
                    .get()
                password = providers.environmentVariable("CI_DEPLOY_TOKEN")
                    .orElse(providers.environmentVariable("GRADLE_PUBLISH_MAVEN_PASSWORD"))
                    .orElse(providers.gradleProperty("jabel.publish.password"))
                    .orNull
            }
        }
    }
}
