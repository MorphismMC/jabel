package net.morphismmc.jabel.buildlogic

object JabelBuildConstants {
    // Keep in sync with the canonical list in jabel-javac-plugin:
    // net.morphismmc.jabel.javac.JavacInternals#REQUIRED_ADD_OPENS
    // (see root AGENTS.md).
    val ADD_OPENS: List<String> = listOf(
        "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED"
    )

    val FORBIDDEN_JAVA9_TOKENS: List<String> = listOf(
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
}
