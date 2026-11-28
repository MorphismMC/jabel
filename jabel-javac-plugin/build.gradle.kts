import net.morphismmc.jabel.buildlogic.JabelBuildConstants

plugins {
    id("jabel.java-conventions")
    id("jabel.publishing-conventions")
    alias(libs.plugins.shadow)
}

dependencies {
    implementation(libs.asm)
    implementation(libs.asm.commons)
}

tasks.shadowJar {
    archiveClassifier.set("")
    relocate("org.objectweb.asm", "net.morphismmc.jabel.shaded.asm")
    mergeServiceFiles()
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

tasks.named<JavaCompile>("compileTestJava") {
    // Prevent javac from falling back to compileClasspath when searching for Plugin services
    options.annotationProcessorPath = files(prepareEmptyProcDir)
}

tasks.withType<Test>().configureEach {
    jvmArgs(JabelBuildConstants.ADD_OPENS)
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
            artifact(tasks.shadowJar)
            artifact(tasks.named("sourcesJar"))
            artifact(tasks.named("javadocJar"))
        }
    }
}
