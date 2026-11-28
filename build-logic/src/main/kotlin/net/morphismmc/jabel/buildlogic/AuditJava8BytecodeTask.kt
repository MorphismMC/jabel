package net.morphismmc.jabel.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.charset.StandardCharsets

@CacheableTask
abstract class AuditJava8BytecodeTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classDirs: ConfigurableFileCollection

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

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
            for (token in JabelBuildConstants.FORBIDDEN_JAVA9_TOKENS) {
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
