# AGENTS.md — jabel-gradle-plugin

Working notes for editing the Gradle plugin. Read the root `AGENTS.md` first.

## Layout

| File | Role |
| :--- | :--- |
| `gradle/JabelGradlePlugin` | `Plugin<Project>`: extension + `jabelCompilerPlugin` configuration + task wiring. |
| `gradle/JabelExtension` | DSL model — all `Property`/`SetProperty` with conventions set in `apply`. |
| `build.gradle.kts` | `java-gradle-plugin` registration (`id = "net.morphismmc.jabel"`), `jabelPluginJar` config resolving `:jabel-javac-plugin`'s `jabelShadedPlugin`, `generatePluginProperties` writing `jabel-gradle-plugin.properties` (version baked into the JAR). |

## Design decisions to preserve

- **Lazy wiring**: plugin args are added through `CommandLineArgumentProvider`s
  on `options.forkOptions.jvmArgumentProviders` / `options.compilerArgumentProviders`,
  evaluated at execution time — respects `enabled = false` and task-graph
  changes without `afterEvaluate` surprises for the arg lists themselves.
- `options.release = 8` / `includeTests` / IDE sync *are* applied in
  `project.afterEvaluate` because they depend on user build-script values.
- `options.release` is only set when the user hasn't set it — never clobber
  explicit configuration.
- `configureIde` eagerly applies `IdeaPlugin` but only *reacts* to
  `EclipsePlugin` (`plugins.withType`) — don't force-apply Eclipse.
- `loadPluginVersion()` reads `jabel-gradle-plugin.properties` generated at
  build time; the hard-coded `"2.0.0-SNAPSHOT"` fallback must match
  `jabel.version` in root `gradle.properties`.
- `REQUIRED_ADD_OPENS` duplicates `JavacInternals.REQUIRED_ADD_OPENS` — keep in
  sync (4 locations total, see root `AGENTS.md`); `AddOpensParityTest` loads the
  canonical list from the shaded plugin JAR and asserts equality. Note the
  Gradle plugin passes them **without** the `-J` prefix via
  `forkOptions.jvmArgumentProviders` (they are JVM args of the forked compiler,
  not javac args).
- `-Xplugin:jabel ...` is only emitted when the user sets non-default options —
  Jabel auto-starts from `-processorpath`, so an empty arg list is correct.

## Testing

```shell
./gradlew :jabel-gradle-plugin:test
```

- Tests are TestKit functional tests writing a throwaway consumer build into
  `@TempDir` and running `GradleRunner.withPluginClasspath()`.
- `System.getProperty("jabel.plugin.jar")` must resolve — supplied by
  `JabelPluginJarArgumentProvider(jabelPluginJar)` on the test JVM; if tests
  fail with NPE on that property, the `jabelShadedPlugin` artifact didn't build.
- Assertions cover: `v52` major version of emitted classes, the
  `Jabel v2 initialized` debug banner, `IdeaModel`/`EclipseModel` sync values,
  and `configureIde = false` opt-out.
- When adding an extension property: give it a `convention(...)` in `apply`,
  mirror it in the `CompilerArgumentProviders` when it maps to a `-Xplugin`
  option, and extend `JabelGradlePluginFunctionalTest`.

## Cross-module coupling

- Changing a plugin option name in `jabel-javac-plugin`'s `JabelConfig.parse`
  requires matching changes here (`asArguments()`), in
  `jabel-maven-plugin` (`JabelMavenConfig.buildXPluginArg`), and in all docs.
- The extension property names are camelCase (`keepSealedMetadata`) while
  plugin args are kebab-case (`keep-sealed-metadata`) — keep the mapping exact.
