# build-logic

Gradle composite build (`includeBuild("build-logic")` in the root
`settings.gradle.kts`) providing the shared convention plugins and helpers used
by all Jabel modules.

## Convention plugins (`src/main/kotlin`)

| Plugin ID | Applies to | What it sets |
| :--- | :--- | :--- |
| `jabel.java-conventions` | `jabel-javac-plugin`, `jabel-gradle-plugin`, `jabel-maven-plugin` | `java-library`, group/version from `gradle.properties`, sources+javadoc JARs, `options.release = 17` + UTF-8, JUnit 5 (`junit-bom`, `junit-jupiter`, `junit-platform-launcher`) + `useJUnitPlatform()`. |
| `jabel.publishing-conventions` | publishable plugin modules | `maven-publish`, full POM metadata (Apache-2.0 license, GitHub SCM, developer info), and the `morphismmc` Maven repo (`https://repo.morphismmc.net/releases` by default, credentials `ci-deploy` / `CI_DEPLOY_TOKEN`, overridable via `GRADLE_PUBLISH_REPO_URL`, `GRADLE_PUBLISH_MAVEN_USER`, `GRADLE_PUBLISH_MAVEN_PASSWORD`, or `jabel.publish.*`). |
| `jabel.example-conventions` | `example` | Bare `java` plugin + group/version only — the example wires compilation manually. |

## Helpers (`net.morphismmc.jabel.buildlogic`)

- **`JabelBuildConstants`** — `ADD_OPENS`: the 7 `--add-opens` flags shared by
  the example build and the javac-plugin test JVMs; `FORBIDDEN_JAVA9_TOKENS`:
  the byte-level token list audited by the task below.
- **`AuditJava8BytecodeTask`** — cacheable task used by `example`: walks
  `classDirs`, asserts `0xCAFEBABE` + major ≤ 52 + no forbidden Java 9+ tokens,
  and writes a report listing every audited class. Fails when no classes found.

## Version catalog

`settings.gradle.kts` re-exports the root `gradle/libs.versions.toml` as the
`libs` catalog so convention plugins resolve the same dependency versions as
the main build (ASM, JUnit, Shadow, Maven APIs…).

## Layout note

This directory replaced an earlier `buildSrc` setup; all shared build logic
lives exclusively here.
