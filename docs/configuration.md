# Configuration Reference

Detailed build-tool configuration, manual compiler flags, and `-Xplugin:jabel` options.

## Gradle (`jabel-gradle-plugin`)

Add the MorphismMC Maven repository in `settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        maven("https://repo.morphismmc.net/releases")
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        maven("https://repo.morphismmc.net/releases")
        mavenCentral()
    }
}
```

Apply `net.morphismmc.jabel` with a JDK 17, 21, or 25 toolchain in `build.gradle.kts`:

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
    // Optional configuration (all properties have defaults):
    // disabledModules.add("switch-patterns")
    // keepSealedMetadata = true
    // includeTests = true
    // configureIde = true       // syncs IntelliJ IDEA / Eclipse source level with toolchain while keeping Java 8 bytecode
    // ideLanguageLevel = 25     // optional explicit IDE language level override
}
```

The plugin automatically enables `options.fork = true`, injects the required `--add-opens` JVM flags, sets `options.release = 8`, synchronizes IntelliJ IDEA / Eclipse source language levels, and adds `jabel-javac-plugin` to `annotationProcessor`.

### `jabel { }` Extension Options

| Property | Type / Default | Description |
| :--- | :--- | :--- |
| `enabled` | `Property<Boolean>` = `true` | Master switch. When `false`, no `--add-opens` or plugin args are injected and `release`/`fork` are untouched. |
| `disabledModules` | `SetProperty<String>` = `[]` | Feature IDs to disable (e.g. `add("switch-patterns")`). |
| `keepSealedMetadata` | `Property<Boolean>` = `false` | Keep `PermittedSubclasses` on sealed types instead of stripping it for strict `v52` output. |
| `debug` | `Property<Boolean>` = `false` | Print the `Jabel v2 initialized` banner during compilation. |
| `configureRelease8` | `Property<Boolean>` = `true` | Set `options.release = 8` when not already specified. |
| `includeTests` | `Property<Boolean>` = `false` | Also configure `compileTestJava` and `testAnnotationProcessor`. |
| `configureIde` | `Property<Boolean>` = `true` | Sync IntelliJ IDEA / Eclipse source language level while keeping `1.8` target bytecode. |
| `ideLanguageLevel` | `Property<Integer>` = toolchain | Explicit IDE source level override (e.g. `25`). |
| `pluginCoordinates` | `Property<String>` = `net.morphismmc:jabel-javac-plugin:<own version>` | Dependency notation used when `jabelCompilerPlugin` has no explicit dependencies. |

To override the `jabel-javac-plugin` artifact directly:

```kotlin
dependencies {
    jabelCompilerPlugin("net.morphismmc:jabel-javac-plugin:2.0.0")
    // or jabelCompilerPlugin(files("libs/jabel-javac-plugin.jar"))
}
```

See [jabel-gradle-plugin/README.md](../jabel-gradle-plugin/README.md) for additional module details.

## Maven

Add the MorphismMC Maven repository to your `pom.xml` (both `<pluginRepositories>` for `jabel-maven-plugin` and `<repositories>` for `jabel-javac-plugin`):

```xml
<pluginRepositories>
    <pluginRepository>
        <id>morphismmc</id>
        <url>https://repo.morphismmc.net/releases</url>
    </pluginRepository>
</pluginRepositories>

<repositories>
    <repository>
        <id>morphismmc</id>
        <url>https://repo.morphismmc.net/releases</url>
    </repository>
</repositories>
```

### Option 1: Lifecycle Extension (Recommended)

Register `jabel-maven-plugin` with `<extensions>true</extensions>` (or in `.mvn/extensions.xml`) to automatically inject `<fork>true</fork>`, `<release>8</release>`, all 7 `-J--add-opens=...` flags, and `jabel-javac-plugin` into `maven-compiler-plugin`:

```xml
<plugin>
    <groupId>net.morphismmc</groupId>
    <artifactId>jabel-maven-plugin</artifactId>
    <version>2.0.0-SNAPSHOT</version>
    <extensions>true</extensions>
    <configuration>
        <!-- Optional:
        <disabledModules><module>switch-patterns</module></disabledModules>
        <keepSealedMetadata>true</keepSealedMetadata>
        <includeTests>true</includeTests>
        <debug>true</debug>
        -->
    </configuration>
</plugin>
```

### Option 2: `configure` Goal

Without `<extensions>true</extensions>`, bind the `configure` goal (default phase `initialize`):

```xml
<plugin>
    <groupId>net.morphismmc</groupId>
    <artifactId>jabel-maven-plugin</artifactId>
    <version>2.0.0-SNAPSHOT</version>
    <executions>
        <execution>
            <goals>
                <goal>configure</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

### Maven Parameters & Properties

Parameters can be set in `<configuration>` or via `-D` properties:

| Parameter | Property | Default | Description |
| :--- | :--- | :--- | :--- |
| `enabled` | `jabel.enabled` | `true` | Master switch. |
| `disabledModules` | `jabel.disabledModules` | — | Feature IDs to disable (`<module>` entries or comma-separated). |
| `keepSealedMetadata` | `jabel.keepSealedMetadata` | `false` | Keep `PermittedSubclasses` on sealed types. |
| `debug` | `jabel.debug` | `false` | Print `Jabel v2 initialized`. |
| `configureRelease8` | `jabel.configureRelease8` | `true` | Inject `<release>8</release>` when no `release`/`source`/`target` is set. |
| `includeTests` | `jabel.includeTests` | `false` | Also configure test-compile executions. |
| `pluginGroupId` | — | `net.morphismmc` | Group ID for the `annotationProcessorPaths` entry. |
| `pluginArtifactId` | — | `jabel-javac-plugin` | Artifact ID for the `annotationProcessorPaths` entry. |
| `pluginVersion` | — | plugin version | Version for the `annotationProcessorPaths` entry. |

See [jabel-maven-plugin/README.md](../jabel-maven-plugin/README.md) for DOM merging behavior and details.

### Option 3: Manual `maven-compiler-plugin` Configuration

If you prefer not to use `jabel-maven-plugin`, configure `maven-compiler-plugin` manually with `fork`, all 7 `-J--add-opens` flags, `release=8`, and `jabel-javac-plugin` on `annotationProcessorPaths`:

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-compiler-plugin</artifactId>
    <version>3.13.0</version>
    <configuration>
        <release>8</release>
        <fork>true</fork>
        <compilerArgs>
            <arg>-J--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED</arg>
            <arg>-J--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED</arg>
            <arg>-J--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED</arg>
            <arg>-J--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED</arg>
            <arg>-J--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED</arg>
            <arg>-J--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED</arg>
            <arg>-J--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED</arg>
        </compilerArgs>
        <annotationProcessorPaths>
            <path>
                <groupId>net.morphismmc</groupId>
                <artifactId>jabel-javac-plugin</artifactId>
                <version>2.0.0-SNAPSHOT</version>
            </path>
        </annotationProcessorPaths>
    </configuration>
</plugin>
```

## Raw `javac` & Plugin Options

Jabel auto-starts when `jabel-javac-plugin` is present on `-processorpath`. To pass options explicitly, add `-Xplugin:jabel`:

```shell
javac --release 8 \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED \
  -processorpath jabel-javac-plugin-2.0.0-SNAPSHOT.jar \
  "-Xplugin:jabel disable=switch-patterns keep-sealed-metadata" \
  MyApp.java
```

Available `-Xplugin:jabel` options:

- `disable=<id1,id2>`: disable specific feature modules (`modern-syntax`, `private-interface-methods`, `records`, `sealed`, `switch-patterns`, `primitive-patterns`, `unnamed-variables`, `flexible-constructors`, `compact-main`)
- `keep-sealed-metadata` (or `keep-sealed-metadata=true`): preserve `PermittedSubclasses` on sealed types instead of stripping it
- `debug` (or `debug=true`): print the initialization summary
- `target=<release>`: lowering target release (default `8`, must be `>= 8`); clamps the emitted classfile version and skips feature modules whose `minTarget` exceeds it

## IntelliJ IDEA API Inspection

When targeting `--release 8`, `javac` rejects standard library APIs missing from Java 8 (such as `List.of` or `StackWalker`). To align IntelliJ IDEA's editor inspections:

1. Open **Configure inspections** on the language level / API usage inspection.
2. Find **Usages of API which isn't available at the configured language level**.
3. Set **Higher than** to **8 - Lambdas, type annotations etc.**

![IntelliJ IDEA Language Level Inspection](images/idea-setting-language-level-inspection.png)
