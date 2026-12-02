# Jabel - use modern Java 9–25 syntax when targeting Java 8

> Because life is too short to wait for your users to upgrade their Java!

> Independent fork of [bsideup/jabel](https://github.com/bsideup/jabel) (Apache 2.0), published under the `net.morphismmc` namespace.

## Highlights

- **Write Java 9–25 syntax, run on Java 8**: Compiles modern language features down to strict Java 8 (`v52`) classfiles.
- **Zero runtime dependencies**: No shaded runtime library or agent is needed on your application's classpath.
- **`--release 8` API safety**: Java 9+ standard library APIs (such as `List.of()` or `String.isBlank()`) are still caught at compile time so artifacts remain safe on Java 8.

## Requirements

- **Build JDK**: JDK 17, 21, or 25
- **Runtime JRE**: Java 8 or newer

## Supported Syntax

- **Java 9–16**: `var`, switch expressions, text blocks, `instanceof` pattern matching, private interface methods, records (no `@Desugar` needed), diamond anonymous classes, effectively final try-with-resources, `@SafeVarargs` on private methods, local enums / static inner members
- **Java 17**: Sealed classes and interfaces
- **Java 21**: Pattern matching for `switch`, record patterns, guarded `when` clauses
- **Java 22**: Unnamed variables and patterns (`_`)
- **Java 25**: Primitive patterns in `instanceof` / `switch`, flexible constructor bodies (statements before `super(...)` / `this(...)`), compact source files & instance `main`

See [Supported Language Features](docs/features.md) for the full feature list and module IDs.

## Quick Start

### Gradle

Add the MorphismMC Maven repository, then put `jabel` on the
annotation-processor path in `build.gradle.kts` with a JDK 17, 21, or 25 toolchain:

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
        languageVersion = JavaLanguageVersion.of(21) // or 17 / 25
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

Jabel auto-starts from `-processorpath` and opens the required `jdk.compiler`
packages at runtime, so no `options.fork` or `--add-opens` flags are needed.
(They remain the preferred mechanism when you control the javac JVM — see the
[Configuration Reference](docs/configuration.md).)

### Maven

Add the MorphismMC Maven repository and wire `jabel` into `maven-compiler-plugin`:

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
                        <version>2.0.0-SNAPSHOT</version>
                    </path>
                </annotationProcessorPaths>
            </configuration>
        </plugin>
    </plugins>
</build>
```

For full Gradle/Maven options, forked-javac flag configuration, and raw `javac` / `-Xplugin:jabel` usage, see the [Configuration Reference](docs/configuration.md).

## IDE Support

### IDE Language Level

Keep the IDE's source language level on the toolchain JDK while targeting
Java 8: in Gradle, set `java.sourceCompatibility` to the toolchain version
(IntelliJ imports it); the `options.release = 8` on `compileJava` keeps the
emitted bytecode at `v52`.

### IntelliJ IDEA API Inspection

When targeting `--release 8`, the compiler rejects Java 9+ standard library APIs. To get matching editor warnings in IntelliJ IDEA:

- Open **Configure inspections** on the language level / API usage inspection
- Find **Usages of API which isn't available at the configured language level**
- Set **Higher than** to **8 - Lambdas, type annotations etc.**

![IntelliJ IDEA Language Level Inspection](docs/images/idea-setting-language-level-inspection.png)

## Documentation

- [Supported Language Features](docs/features.md) — feature matrix, module IDs, and `--release 8` behavior
- [Configuration Reference](docs/configuration.md) — Gradle wiring, `maven-compiler-plugin` configuration, and raw `javac` options
- [Architecture & Contributor Guide](docs/architecture.md) — v2 pipeline design, repository modules, and verification matrix
