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
    sourceCompatibility = JavaVersion.VERSION_21 // IDE language level
}

dependencies {
    annotationProcessor("net.morphismmc:jabel:2.0.0-SNAPSHOT")
}

tasks.compileJava {
    options.release.set(8)
}
```
<!-- x-release-please-end -->

### Maven (`pom.xml`)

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
            <version>3.13.0</version>
            <configuration>
                <release>8</release>
                <annotationProcessorPaths>
                    <path>
                        <groupId>net.morphismmc</groupId>
                        <artifactId>jabel</artifactId>
                        <version>2.0.0-SNAPSHOT</version> <!-- x-release-please-version -->
                    </path>
                </annotationProcessorPaths>
            </configuration>
        </plugin>
    </plugins>
</build>
```

Jabel auto-starts from `-processorpath` and opens the needed `jdk.compiler` packages at runtime. See the [Configuration Reference](docs/configuration.md) for Groovy DSL, explicit `--add-opens` flags, test-compile setup, and `-Xplugin:jabel` options.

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

See [Supported Language Features](docs/features.md) for module IDs and per-feature lowering behavior.

## How It Works

```mermaid
flowchart LR
    Src["Java 9-25 Source"] --> Frontend["Thin javac Frontend (--release 8 + Source.Feature Unlocks + Phantom Symbols)"]
    Frontend --> Backend["Pure ASM Lowering (In-memory JavaFileManager)"]
    Backend --> Out["Strict Java 8 v52 .class (Zero Runtime Deps)"]
```

See the [Architecture & Contributor Guide](docs/architecture.md) for pipeline details and contributor verification commands.

## IDE Setup

Keep your IDE source language level on the toolchain JDK (via `java.sourceCompatibility` in Gradle) while `options.release.set(8)` targets Java 8 bytecode. To flag Java 9+ standard library APIs inside IntelliJ IDEA:

1. Open **Configure inspections** on the language level / API usage inspection.
2. Find **Usages of API which isn't available at the configured language level**.
3. Set **Higher than** to **8 - Lambdas, type annotations etc.**

![IntelliJ IDEA Language Level Inspection](docs/images/idea-setting-language-level-inspection.png)

## Documentation

| Guide | Contents |
| :--- | :--- |
| [Supported Language Features](docs/features.md) | Feature matrix, module IDs, and lowering behavior |
| [Configuration Reference](docs/configuration.md) | Gradle, Maven, raw `javac`, and `-Xplugin:jabel` options |
| [Architecture &amp; Contributor Guide](docs/architecture.md) | Two-stage v2 pipeline, package DAG, and test matrix |
| [Example Module](example/README.md) | End-to-end JDK 25 → Java 8 HotSpot verification sample |
| [Contributing Guide](CONTRIBUTING.md) | Local setup, code checks, Conventional Commits, and PRs |
| [Changelog](CHANGELOG.md) | Release history and notable changes |

## Credits & License

- **Upstream**: Independent fork of [bsideup/jabel](https://github.com/bsideup/jabel) — see [NOTICE](NOTICE).
- **Powered by**: [OW2 ASM](https://asm.ow2.io/) for bytecode lowering and [Lenni0451/Reflect](https://github.com/Lenni0451/Reflect) for runtime module opening.
- **License**: [Apache License, Version 2.0](LICENSE).
