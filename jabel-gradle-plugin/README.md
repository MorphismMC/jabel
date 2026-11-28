# jabel-gradle-plugin

Gradle plugin `net.morphismmc.jabel` — the recommended way to use Jabel.
It wires `jabel-javac-plugin` into compilation and automates everything javac
needs on JDK 17/21/25: `options.fork`, the seven `--add-opens` JVM flags,
`--release 8`, `-Xplugin:jabel` options, and IDE language-level sync.

## Usage

```kotlin
plugins {
    java
    id("net.morphismmc.jabel") version "2.0.0-SNAPSHOT"
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21) // or 17 / 25
    }
}

jabel {
    // optional — all properties have conventions, see below
}
```

## `jabel { }` extension

| Property | Type / default | Description |
| :--- | :--- | :--- |
| `enabled` | `Property<Boolean>` = `true` | Master switch. When `false`, no add-opens/plugin args are injected and release/fork are left alone. |
| `disabledModules` | `SetProperty<String>` = `[]` | Feature IDs to disable, e.g. `add("switch-patterns")`. |
| `keepSealedMetadata` | `Property<Boolean>` = `false` | Keep `PermittedSubclasses` on sealed types instead of stripping for strict v52 output. |
| `debug` | `Property<Boolean>` = `false` | Print the `Jabel v2 initialized` banner during compilation. |
| `configureRelease8` | `Property<Boolean>` = `true` | Set `options.release = 8` when not already specified. |
| `includeTests` | `Property<Boolean>` = `false` | Also configure `compileTestJava` + `testAnnotationProcessor`. |
| `configureIde` | `Property<Boolean>` = `true` | Sync IntelliJ IDEA / Eclipse source level while keeping 1.8 target bytecode. |
| `ideLanguageLevel` | `Property<Integer>` = toolchain | Explicit IDE source level override (e.g. `25`). |
| `pluginCoordinates` | `Property<String>` = `net.morphismmc:jabel-javac-plugin:<own version>` | Dependency notation used when `jabelCompilerPlugin` has no explicit deps. |

## `jabelCompilerPlugin` configuration

The plugin creates a resolvable `jabelCompilerPlugin` configuration that
`annotationProcessor` extends from (and `testAnnotationProcessor` when
`includeTests = true`). Override the compiler plugin entirely by adding a
direct dependency:

```kotlin
dependencies {
    jabelCompilerPlugin("net.morphismmc:jabel-javac-plugin:2.0.0")
    // or jabelCompilerPlugin(files("libs/jabel-javac-plugin.jar"))
}
```

## What it configures

- `compileJava`: `options.fork = true`, `options.release = 8` (unless set),
  `--add-opens` via `forkOptions.jvmArgumentProviders`, `-Xplugin:jabel ...`
  via `compilerArgumentProviders` (only when options are non-default — Jabel
  auto-starts from `-processorpath` otherwise).
- IDE sync (`configureIde`): applies the `idea` plugin and sets
  `IdeaModel`/`EclipseModel` source language level to the toolchain JDK (or
  `ideLanguageLevel`) while pinning target bytecode to 1.8.

## Building & testing

```shell
./gradlew :jabel-gradle-plugin:test
```

Functional tests use Gradle TestKit (`GradleRunner.withPluginClasspath()`) and
a real `jabel-javac-plugin` shadow JAR injected via the `jabelPluginJar`
configuration → `-Djabel.plugin.jar` system property.
