# AGENTS.md — jabel-maven-plugin

Working notes for editing the Maven plugin. Read the root `AGENTS.md` first.

## Layout

| File | Role |
| :--- | :--- |
| `maven/JabelMavenLifecycleParticipant` | `@Named("jabel") @Singleton` `AbstractMavenLifecycleParticipant`; rewrites `maven-compiler-plugin` for all projects in `afterProjectsRead`. Requires `META-INF/sisu/javax.inject.Named`. |
| `maven/JabelConfigureMojo` | `configure` goal (`initialize`, threadSafe). Parses params → `JabelMavenConfig` → `MavenCompilerConfigurator`. |
| `maven/JabelMavenConfig` | Immutable config model; `fromDom(Xpp3Dom)` for the extension path, `buildXPluginArg()`, baked-in `DEFAULT_VERSION` from `jabel-maven-plugin.properties`. |
| `maven/MavenCompilerConfigurator` | Pure DOM-mutation logic — all `maven-compiler-plugin` rewriting lives here. |
| `build.gradle.kts` | `GenerateMavenPluginDescriptorTask` emits `META-INF/maven/plugin.xml` by hand; `generateMavenPluginProperties` bakes coordinates into the JAR; `jabelPluginJar` resolves `:jabel-javac-plugin`'s `jabelShadedPlugin` for tests. |
| `resources/META-INF/sisu/javax.inject.Named` | Sisu index listing the participant class — required for `<extensions>true</extensions>` discovery. |

## Design decisions to preserve

- **Gradle-built Maven plugin**: `plugin.xml` is generated manually in
  `build.gradle.kts`, not by `maven-plugin-plugin`. If you add/rename a Mojo
  parameter, update the task's `<parameters>`/`<configuration>` blocks AND the
  `@Parameter` annotations — the test only checks a few strings.
- Maven deps are `compileOnly` in Gradle (provided by the Maven runtime) and
  `testImplementation` for tests — don't promote them to `implementation`.
- DOM merge semantics in `MavenCompilerConfigurator`:
  - `fork` is set only if absent/blank (`setChildIfAbsent`).
  - `release=8` only when `release`, `source`, and `target` are all unset.
  - `compilerArgs`/`annotationProcessorPaths` are merged deduplicatively —
    second `configureProject` call must be a no-op (tested).
  - Execution overlays only touch executions that already declare
    `compilerArgs`/`annotationProcessorPaths`/`fork`; `default-testCompile` /
    `test-compile` phase executions are skipped unless `includeTests`.
- `JabelMavenLifecycleParticipant` matches the plugin by artifactId
  `jabel-maven-plugin` only (no groupId check) — intentional leniency; tighten
  only with a test update.
- `REQUIRED_ADD_OPENS` here uses the **`-J` prefix** (they go into
  `maven-compiler-plugin`'s `<compilerArgs>`) — opposite of the Gradle plugin
  which passes them as JVM args. Keep in sync with the other 3 copies;
  `AddOpensParityTest` verifies parity against the canonical list.
- `-Xplugin:jabel` is appended to `compilerArgs` **only when non-default
  options exist** (`buildXPluginArg()` may return `null`) — auto-start from
  `annotationProcessorPaths` covers the default case.
- `JabelConfigureMojo.pluginVersion` field initializer uses
  `JabelMavenConfig.DEFAULT_VERSION` (properties file), while the generated
  `plugin.xml` also emits a `default-value` — both must resolve to the project
  version.

## Testing

```shell
./gradlew :jabel-maven-plugin:test
```

- `MavenCompilerConfiguratorTest` — DOM merge/idempotency/`fromDom` parsing,
  all in-memory `MavenProject` models.
- `JabelMavenPluginIntegrationTest` — Sisu index + `plugin.xml` presence, Mojo
  execution against a real `MavenProject`, then a **real forked `javac`** using
  the generated config; requires `-Djabel.plugin.jar` (wired by
  `JabelPluginJarArgumentProvider`). NPE there = `jabelShadedPlugin` missing.
- New config options must be added in *five* places: `JabelMavenConfig`
  (field + `fromDom` + accessors + `equals`/`hashCode` + `buildXPluginArg`),
  `JabelConfigureMojo` (`@Parameter` + setter), `GenerateMavenPluginDescriptorTask`
  (`<parameters>` + `<configuration>`), the participant docs, `docs/configuration.md`,
  and the module `README.md`.

## Cross-module coupling

Option names must match `JabelConfig.parse` in `jabel-javac-plugin`
(kebab-case args) and `JabelExtension` in `jabel-gradle-plugin`
(camelCase DSL). Feature IDs come from `LanguageFeature.id()` — the
`disabledModules` list is validated at compile time inside javac, not here.
