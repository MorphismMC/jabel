<div align="center">

# Jabel

Use modern Java 9–25 syntax when targeting Java 8

*Because life is too short to wait for your users to upgrade their Java!*

[![CI](https://img.shields.io/github/actions/workflow/status/morphismx/jabel/ci.yml?branch=main&style=flat-square&logo=githubactions&logoColor=white&label=CI)](https://github.com/morphismx/jabel/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/morphismx/jabel?style=flat-square&logo=github&label=Release&color=4f46e5)](https://github.com/morphismx/jabel/releases)
[![Maven](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Frepo.morphismmc.net%2Freleases%2Fnet%2Fmorphismmc%2Fjabel%2Fmaven-metadata.xml&style=flat-square&logo=apachemaven&logoColor=white&label=Maven&color=ea580c)](https://repo.morphismmc.net/releases/net/morphismmc/jabel/)
[![License](https://img.shields.io/badge/License-Apache--2.0-64748b?style=flat-square)](LICENSE)

[Quick Start](#quick-start) ·
[Supported Syntax](#supported-syntax) ·
[How It Works](#how-it-works) ·
[IDE Setup](#ide-setup) ·
[Docs](#documentation) ·
[Changelog](CHANGELOG.md)

</div>

---

Jabel is a `javac` compiler plugin that compiles Java 9–25 source directly into strict Java 8 (`v52`) bytecode — no runtime dependencies, no extra build step.

## Highlights

- **Write Java 9–25 syntax, run on Java 8**: Compiles modern language features down to strict Java 8 (`v52`) classfiles.
- **Zero runtime dependencies**: No shaded runtime library or agent is needed on your application's classpath.
- **`--release 8` API safety**: Java 9+ standard library APIs (such as `List.of()` or `String.isBlank()`) are still caught at compile time so artifacts remain safe on Java 8.

## Quick Start

### Gradle (`build.gradle.kts`)

<!-- x-release-please-start-version -->
```kotlin
plugins {
    java
}

repositories {
    maven("https://repo.morphismmc.net/releases")
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21) // JDK 17+ (e.g. 17, 21, 25)
    }
}

dependencies {
    annotationProcessor("net.morphismmc:jabel:2.0.0")
}

tasks.compileJava {
    options.release.set(8)
    sourceCompatibility = "21" // IDE language level
}
```
<!-- x-release-please-end -->

### Maven (`pom.xml`)

<!-- x-release-please-start-version -->
```xml
<repositories>
    <repository>
        <id>morphismmc</id>
        <url>https://repo.morphismmc.net/releases</url>
    </repository>
</repositories>

<build>
    <plugins>
        <plugin>
            <groupId>org.apache.maven.plugins</groupId>
            <artifactId>maven-compiler-plugin</artifactId>
            <configuration>
                <release>8</release>
                <annotationProcessorPaths>
                    <path>
                        <groupId>net.morphismmc</groupId>
                        <artifactId>jabel</artifactId>
                        <version>2.0.0</version>
                    </path>
                </annotationProcessorPaths>
            </configuration>
        </plugin>
    </plugins>
</build>
```
<!-- x-release-please-end -->

Jabel auto-starts from `-processorpath` and opens the required `jdk.compiler` packages at runtime, so neither `fork` nor `--add-opens` flags are required. For test sources in Gradle, apply the same settings to `compileTestJava` / `testAnnotationProcessor` (Maven's `annotationProcessorPaths` applies to both main and test compilation automatically).

### Raw `javac` & Plugin Options

<!-- x-release-please-start-version -->
```shell
javac --release 8 -processorpath jabel-2.0.0.jar "-Xplugin:jabel keep-sealed-metadata" MyApp.java
```
<!-- x-release-please-end -->

Available `-Xplugin:jabel` options (pass via `options.compilerArgs.add("-Xplugin:jabel ...")` in Gradle or `<compilerArgs><arg>-Xplugin:jabel ...</arg></compilerArgs>` in Maven):

- `keep-sealed-metadata` (or `keep-sealed-metadata=true`): preserve `PermittedSubclasses` on sealed types instead of stripping it
- `debug` (or `debug=true`): print the initialization summary

<details>
<summary>Explicit <code>--add-opens</code> flags (optional, avoids runtime fallback)</summary>

Forking `javac` and passing these flags explicitly remains the preferred mechanism when strict module access is desired (prefix each flag with `-J` for Maven `<compilerArgs>` or raw `javac`):

```kotlin
tasks.compileJava {
    options.release.set(8)
    options.isFork = true
    options.forkOptions.jvmArgs(
        "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
        "--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED",
    )
}
```

</details>

## Supported Syntax

| Java Version | Features |
| :--- | :--- |
| **Java 9–16** | `var`, switch expressions, text blocks, `instanceof` patterns, private interface methods, records (no `@Desugar` needed), diamond anonymous classes, effectively final try-with-resources, `@SafeVarargs` on private methods, local enums & static inner members |
| **Java 17** | Sealed classes and interfaces |
| **Java 21** | Pattern matching for `switch`, record patterns, guarded `when` clauses |
| **Java 22** | Unnamed variables and patterns (`_`) |
| **Java 25** | Primitive patterns in `instanceof` / `switch`, flexible constructor bodies, compact source files & instance `main` |

> [!NOTE]
> Standard library APIs added in Java 9+ (such as `List.of()`, `String.isBlank()`, or covariant `ByteBuffer.flip()` overrides) remain rejected under `--release 8`.

See [Built-In Feature Modules](docs/architecture.md#built-in-feature-modules) for per-feature lowering behavior.

## How It Works

```mermaid
flowchart LR
    Src["Java 9-25 Source"] --> Frontend["Thin javac Frontend (--release 8 + Source.Feature Unlocks + Phantom Symbols)"]
    Frontend --> Backend["Pure ASM Lowering (In-memory JavaFileManager)"]
    Backend --> Out["Strict Java 8 v52 .class (Zero Runtime Deps)"]
```

See the [Architecture Guide](docs/architecture.md) for pipeline and lowering details.

## IDE Setup

Keep your IDE source language level on the toolchain JDK (via `sourceCompatibility` on `compileJava` in Gradle — setting `java.sourceCompatibility` does not take effect alongside `options.release`) while `options.release.set(8)` targets Java 8 bytecode. To flag Java 9+ standard library APIs inside IntelliJ IDEA:

1. Open **Configure inspections** on the language level / API usage inspection.
2. Find **Usages of API which isn't available at the configured language level**.
3. Set **Higher than** to **8 - Lambdas, type annotations etc.**

![IntelliJ IDEA Language Level Inspection](docs/images/idea-setting-language-level-inspection.png)

## Documentation

| Guide | Contents |
| :--- | :--- |
| [Architecture Guide](docs/architecture.md) | Two-stage v2 pipeline, package DAG, and feature lowering modules |
| [Contributing Guide](CONTRIBUTING.md) | Local setup, verification matrix, Conventional Commits, and PRs |
| [Changelog](CHANGELOG.md) | Release history and notable changes |

## Credits & License

- **Upstream**: Independent fork of [bsideup/jabel](https://github.com/bsideup/jabel) — see [NOTICE](NOTICE).
- **Powered by**: [OW2 ASM](https://asm.ow2.io/) for bytecode lowering and [Lenni0451/Reflect](https://github.com/Lenni0451/Reflect) for runtime module opening.
- **License**: [Apache License, Version 2.0](LICENSE).
