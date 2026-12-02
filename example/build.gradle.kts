import jabel.AuditJava8BytecodeTask
import jabel.JabelBuildConstants

plugins {
    java
}

group = providers.gradleProperty("jabel.group").get()
version = providers.gradleProperty("jabel.version").get()

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

val jabelPlugin = configurations.create("jabelPlugin") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

configurations {
    testImplementation {
        extendsFrom(configurations.implementation.get())
    }
}

dependencies {
    jabelPlugin(project(path = ":jabel-javac-plugin", configuration = "jabelShadedPlugin"))

    testImplementation(libs.junit4)
}

fun JavaCompile.configureJabelCompilation(compilerJavaVersion: Int) {
    javaCompiler.set(javaToolchains.compilerFor {
        languageVersion.set(JavaLanguageVersion.of(compilerJavaVersion))
    })
    options.release.set(8)
    options.encoding = "UTF-8"
    options.isFork = true
    options.forkOptions.jvmArgumentProviders.add(CommandLineArgumentProvider { JabelBuildConstants.ADD_OPENS })
    options.annotationProcessorPath = jabelPlugin
}

val compileJava = tasks.named<JavaCompile>("compileJava") {
    configureJabelCompilation(25)
}

tasks.named<JavaCompile>("compileTestJava") {
    javaCompiler.set(javaToolchains.compilerFor {
        languageVersion.set(JavaLanguageVersion.of(8))
    })
    sourceCompatibility = "8"
    targetCompatibility = "8"
    options.encoding = "UTF-8"
}

tasks.named<Test>("test") {
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(8))
    })
}

val auditExampleBytecode = tasks.register<AuditJava8BytecodeTask>("auditExampleBytecode") {
    classDirs.from(compileJava.flatMap { it.destinationDirectory })
    reportFile.set(layout.buildDirectory.file("reports/jabel/bytecode-audit.txt"))
}

tasks.check {
    dependsOn(auditExampleBytecode)
}
