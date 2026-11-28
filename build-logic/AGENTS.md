# AGENTS.md — build-logic

Working notes for editing the convention build. Read the root `AGENTS.md` first.

## Rules

- Precompiled script plugins (`*.gradle.kts` in `src/main/kotlin`) are named
  `jabel.<name>-conventions.gradle.kts` → plugin id `jabel.<name>-conventions`.
- Keep convention plugins **dependency-light**: `kotlin-dsl` only, no external
  plugins applied inside scripts unless strictly required (project plugins like
  `java-gradle-plugin` are applied by consumers, not here).
- Shared values that sibling modules need in *their* `build.gradle.kts` go in
  `JabelBuildConstants` (`net.morphismmc.jabel.buildlogic`), not in script
  plugins — script-plugin internals aren't importable from consumer builds.
- `ADD_OPENS` is one of **4 copies** of the required flags (with
  `JavacInternals`, `JabelGradlePlugin`, `MavenCompilerConfigurator`) — keep in
  sync, all 7 entries, exact order.
- `FORBIDDEN_JAVA9_TOKENS` mirrors `BytecodeAuditor.FORBIDDEN_TYPES` in
  `jabel-javac-plugin` tests plus attribute names — update both when lowering
  rules change what must not appear in v52 output.
- `AuditJava8BytecodeTask` is `@CacheableTask`: inputs only via
  `@InputFiles classDirs` (RELATIVE path sensitivity) + `@OutputFile
  reportFile`. Don't add project-relative paths or unannotated state.
- `settings.gradle.kts` here re-creates the `libs` catalog from
  `../gradle/libs.versions.toml` — dependency versions have a single source of
  truth; never pin versions inside convention scripts.

## Tasks/consumers

- `jabel.java-conventions` — used by all three publishable plugin modules.
- `jabel.publishing-conventions` — same three modules; configures the `morphismmc`
  Maven repository (`https://repo.morphismmc.net/releases` by default, user
  `ci-deploy`, password from `CI_DEPLOY_TOKEN` or `GRADLE_PUBLISH_*` / `jabel.publish.*`).
- `jabel.example-conventions` + `AuditJava8BytecodeTask` + `ADD_OPENS` — used by
  `example`.
- `JabelBuildConstants` is also imported by `jabel-javac-plugin`'s
  `build.gradle.kts` (test `jvmArgs`).

## Testing changes

```shell
./gradlew help                       # fast: settings + convention plugins compile
./gradlew :example:auditExampleBytecode   # task behavior end-to-end
./gradlew build                      # everything, since all modules consume these plugins
```

There is no dedicated test suite — changes are verified by the consuming
modules' builds/tests.
