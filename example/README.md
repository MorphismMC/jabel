# example

End-to-end verification module and usage reference for Jabel. It compiles real
sources with a JDK 25 toolchain through the actual `jabel-javac-plugin` shadow JAR,
statically audits the emitted classfiles, and then **runs the tests on a genuine Java 8 HotSpot runtime**.

## Source set layout

| Source set | Compiled with | Contents |
| :--- | :--- | :--- |
| `src/main/java` | JDK 25 javac + Jabel → `--release 8` | Feature demos by release (`Java9FeaturesExample` … `Java25FeaturesExample`), `CompactMainExample` (JEP 512 compact source file), plus `JabelExample` and `RecordExample`. |
| `src/test/java` | **JDK 8** javac, no Jabel | JUnit4 tests (`JDKCheck`, `JabelExampleTest`, `RecordExampleTest`, `ModernFeaturesHotSpot8Test`) — must stay Java 8 source-compatible. |

`compileTestJava` and `test` run on a Java 8 toolchain, proving the lowered
bytecode actually executes on HotSpot 8 (`JDKCheck` asserts
`java.lang.StackWalker` is absent, i.e. a real Java 8 runtime). Cross-JDK 17/21/25
compiler matrix coverage lives in `:jabel-javac-plugin:testJdkMatrix`.

## How it's wired (`build.gradle.kts`)

`compileJava` runs `configureJabelCompilation(25)`: toolchain-pinned
`javaCompiler` (JDK 25), `options.release = 8`, `fork = true`, the 7 `--add-opens`
flags (from `JabelBuildConstants.ADD_OPENS`), and the shaded plugin JAR from the
`jabelPlugin` configuration as `options.annotationProcessorPath` (Jabel
auto-starts from `-processorpath`).

This module deliberately does **not** apply `jabel-gradle-plugin` — it exercises
the same wiring the Gradle plugin generates, by hand, so both paths stay
validated.

## Verification tasks

```shell
./gradlew :example:test                   # JUnit4 on Java 8 toolchain
./gradlew :example:auditExampleBytecode   # AuditJava8BytecodeTask: every .class
                                          # must be magic 0xCAFEBABE, major <= 52,
                                          # zero Java 9+ tokens (Record attribute,
                                          # SwitchBootstraps, NestHost, …)
./gradlew :example:check                  # both
```

The audit report is written to `example/build/reports/jabel/bytecode-audit.txt`.
