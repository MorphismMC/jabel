import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.charset.StandardCharsets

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
    jabelPlugin(project(path = ":", configuration = "jabelShadedPlugin"))

    testImplementation(libs.junit4)
}

// Defined in the root build script; keep in sync with
// net.morphismmc.jabel.javac.JavacInternals#REQUIRED_ADD_OPENS.
@Suppress("UNCHECKED_CAST")
val jabelAddOpens = rootProject.extra["jabelAddOpens"] as List<String>

fun JavaCompile.configureJabelCompilation(compilerJavaVersion: Int) {
    javaCompiler.set(javaToolchains.compilerFor {
        languageVersion.set(JavaLanguageVersion.of(compilerJavaVersion))
    })
    options.release.set(8)
    options.encoding = "UTF-8"
    options.isFork = true
    options.forkOptions.jvmArgs = jabelAddOpens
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

// Mirrors BytecodeAuditor.FORBIDDEN_TYPES (constant-pool strings) plus classfile
// attribute names — update both when lowering rules change what must not
// appear in v52 output.
val forbiddenJava9Tokens = listOf(
    "java/lang/Record",
    "java/lang/runtime/ObjectMethods",
    "java/lang/runtime/SwitchBootstraps",
    "java/lang/runtime/ExactConversionsSupport",
    "java/lang/MatchException",
    "java/lang/invoke/StringConcatFactory",
    "PermittedSubclasses",
    "NestHost",
    "NestMembers"
)

abstract class AuditJava8BytecodeTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classDirs: ConfigurableFileCollection

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @get:Input
    abstract val forbiddenTokens: ListProperty<String>

    @TaskAction
    fun audit() {
        var auditedCount = 0
        val auditedNames = mutableListOf<String>()

        classDirs.asFileTree.matching { include("**/*.class") }.forEach { file ->
            auditedCount++
            auditedNames.add(file.name)
            val bytes = file.readBytes()
            DataInputStream(ByteArrayInputStream(bytes)).use { dis ->
                val magic = dis.readInt()
                val minor = dis.readUnsignedShort()
                val major = dis.readUnsignedShort()
                if (magic != 0xCAFEBABE.toInt() || major > 52) {
                    throw GradleException("Invalid Java 8 classfile ${file.name}: major=$major, minor=$minor")
                }
            }
            val text = String(bytes, StandardCharsets.ISO_8859_1)
            for (token in forbiddenTokens.get()) {
                if (text.contains(token)) {
                    throw GradleException("Forbidden Java 9+ token '$token' found in ${file.name}")
                }
            }
        }

        if (auditedCount == 0) {
            throw GradleException("No compiled class files found to audit")
        }

        val outFile = reportFile.get().asFile
        outFile.parentFile.mkdirs()
        outFile.writeText(
            buildString {
                appendLine("Audited $auditedCount class files (all v52 Java 8 compliant):")
                auditedNames.sorted().forEach { appendLine(" - $it") }
            },
            StandardCharsets.UTF_8
        )
        logger.lifecycle("Audited $auditedCount compiled example class files: all valid v52 Java 8 bytecode.")
    }
}

val auditExampleBytecode = tasks.register<AuditJava8BytecodeTask>("auditExampleBytecode") {
    classDirs.from(compileJava.flatMap { it.destinationDirectory })
    reportFile.set(layout.buildDirectory.file("reports/jabel/bytecode-audit.txt"))
    forbiddenTokens.set(forbiddenJava9Tokens)
}

tasks.check {
    dependsOn(auditExampleBytecode)
}
