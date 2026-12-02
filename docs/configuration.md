# Configuration Reference

Detailed build-tool configuration, manual compiler flags, and `-Xplugin:jabel` options.

## Gradle

Add the MorphismMC Maven repository and wire `jabel` onto the
annotation-processor path in `build.gradle.kts` with a JDK 17+
toolchain:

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
    sourceCompatibility = JavaVersion.VERSION_21 // IDE source language level
}

dependencies {
    annotationProcessor("net.morphismmc:jabel:2.0.0-SNAPSHOT")
}

tasks.compileJava {
    options.release.set(8)
}
```
<!-- x-release-please-end -->

Jabel auto-starts from `-processorpath` and opens the required `jdk.compiler`
packages at runtime, so neither `options.fork` nor `--add-opens` flags are
required. To compile test sources with Jabel too, apply the same settings to
`compileTestJava` / `testAnnotationProcessor`.

For stricter behavior you may still fork javac and pass the flags explicitly
(this remains the preferred mechanism — it keeps the runtime fallback unused):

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

See `example/build.gradle.kts` for a complete working setup (it compiles
`src/main` on JDK 25 through the plugin and runs tests on a real Java 8
runtime).

## Maven

Add the MorphismMC Maven repository to your `pom.xml` and wire
`jabel` onto `annotationProcessorPaths` with `<release>8</release>`:

```xml
<repositories>
    <repository>
        <id>morphismmc</id>
        <url>https://repo.morphismmc.net/releases</url>
    </repository>
</repositories>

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
```

Jabel auto-starts from `-processorpath` and opens the required `jdk.compiler`
packages at runtime, so neither `fork` nor `-J--add-opens` flags are required.
To compile test sources with Jabel too, `annotationProcessorPaths` applies to
both `default-compile` and `default-testCompile` executions automatically.

For stricter behavior you may still fork javac and pass the flags explicitly
(this remains the preferred mechanism — it keeps the runtime fallback unused):

```xml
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
</configuration>
```

To pass Jabel options (`keep-sealed-metadata`, `debug`),
add a `-Xplugin` compiler arg:

```xml
<compilerArgs>
    <arg>-Xplugin:jabel keep-sealed-metadata</arg>
</compilerArgs>
```

## Raw `javac` & Plugin Options

Jabel auto-starts when `jabel` is present on `-processorpath`. To pass options explicitly, add `-Xplugin:jabel`:

<!-- x-release-please-start-version -->
```shell
javac --release 8 \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.jvm=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED \
  -J--add-opens=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED \
  -processorpath jabel-2.0.0.jar \
  "-Xplugin:jabel keep-sealed-metadata" \
  MyApp.java
```
<!-- x-release-please-end -->

The `-J--add-opens` flags are the preferred way to grant Jabel access to javac
internals. If they cannot be supplied (e.g. javac launched in-process by an
embedding tool), Jabel best-effort opens the `jdk.compiler` packages at runtime
via the shaded `net.lenni0451:Reflect` library; only when that fallback fails
are the flags reported as required.

Available `-Xplugin:jabel` options:

- `keep-sealed-metadata` (or `keep-sealed-metadata=true`): preserve `PermittedSubclasses` on sealed types instead of stripping it
- `debug` (or `debug=true`): print the initialization summary

## IntelliJ IDEA API Inspection

When targeting `--release 8`, `javac` rejects standard library APIs missing from Java 8 (such as `List.of` or `StackWalker`). To align IntelliJ IDEA's editor inspections:

1. Open **Configure inspections** on the language level / API usage inspection.
2. Find **Usages of API which isn't available at the configured language level**.
3. Set **Higher than** to **8 - Lambdas, type annotations etc.**

![IntelliJ IDEA Language Level Inspection](images/idea-setting-language-level-inspection.png)
