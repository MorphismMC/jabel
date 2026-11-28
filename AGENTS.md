# AGENTS.md — Jabel

Guidance for AI agents and contributors working in this repository.

## Project overview

Jabel is a `javac` compiler plugin that lets you write modern Java 9–25 syntax
(`var`, records, sealed classes, pattern matching `switch`, text blocks, unnamed
variables, primitive patterns, flexible constructor bodies…) while emitting
**strict Java 8 (`v52`) bytecode with zero runtime dependencies**.

Version 2 (this codebase) uses a decoupled two-stage pipeline — no ByteBuddy,
no AST desugaring:

1. **Thin javac frontend** — unlocks `Source.Feature` levels via reflection and
   injects sanitized *Phantom Symbols* so javac accepts modern syntax under
   `--release 8`.
2. **Pure ASM bytecode lowering** — intercepts `.class` output in-memory via a
   `JavaFileManager` wrapper and lowers it to `v52` classfiles.

## Module map

| Module | Type | Purpose |
| :--- | :--- | :--- |
| `jabel-javac-plugin` | Java + Shadow JAR | Self-contained `javac` `Plugin` (`net.morphismmc.jabel.JabelPlugin`). Contains the `javac` frontend, `lowering` ASM engine, and built-in `feature` set. ASM is shaded to `net.morphismmc.jabel.shaded.asm`. |
| `jabel-gradle-plugin` | Java, `java-gradle-plugin` | Gradle plugin `net.morphismmc.jabel` automating `options.fork`, `--add-opens`, `--release 8`, and IDE sync. |
| `jabel-maven-plugin` | Java, `maven-plugin` packaging | Maven plugin + `AbstractMavenLifecycleParticipant` that mutates `maven-compiler-plugin` config. |
| `example` | Java (JUnit4) | End-to-end sample compiled by JDK 25 → v52 (`src/main/java`), executed on a real Java 8 HotSpot runtime (cross-JDK 17/21/25 matrix runs in `:jabel-javac-plugin:testJdkMatrix`). |
| `build-logic` | Kotlin DSL convention plugins | Included build: `jabel.java-conventions`, `jabel.publishing-conventions`, `jabel.example-conventions`, shared constants, `AuditJava8BytecodeTask`. |

Each module has its own `README.md` (usage/architecture) and `AGENTS.md`
(working notes). Read the module-level `AGENTS.md` before editing that module.

## Build & test

The project builds with Gradle and the Foojay toolchain resolver — required
JDK toolchains (8, 17, 21, 25) are auto-provisioned.

```shell
./gradlew clean check          # full verification: unit tests, JDK 17/21/25
                               # contract matrix, bytecode audit, plugin tests,
                               # real Java 8 runtime tests
./gradlew build                # assemble + check
./gradlew :jabel-javac-plugin:testJdkMatrix   # contract tests on JDK 17/21/25
./gradlew :jabel-javac-plugin:test            # contract tests on JDK 25 (default test JVM)
./gradlew :example:test                       # runs on a Java 8 toolchain
./gradlew :example:auditExampleBytecode       # static v52 audit of example output
./gradlew publish              # publishes to https://repo.morphismmc.net/releases
                               # (user: ci-deploy, password: $CI_DEPLOY_TOKEN)
```

Group/version come from `gradle.properties` (`jabel.group`, `jabel.version`),
not `-Pversion`. Dependencies are managed in `gradle/libs.versions.toml`.

## Architecture constraints (enforced — do not break)

`ArchitectureBoundaryTest` audits compiled bytecode, so these rules are
hard requirements, not suggestions:

- `net.morphismmc.jabel.lowering` — pure ASM engine. **Must not** reference
  `com.sun.tools.javac.*`, `com.sun.source.*`, `javac` frontend, or `feature`
  classes anywhere (including constant-pool strings).
- `net.morphismmc.jabel.feature` — language feature modules. **Must not**
  reference `com.sun.tools.javac.*`, `com.sun.source.*`, or the `javac` package.
- `net.morphismmc.jabel.javac` — the *only* package allowed to touch javac
  internals, and only **reflectively** (via `JavacInternals`). Must not depend
  on `feature` classes.
- javac internals are accessed by name (`Class.forName`) — never import
  `com.sun.tools.javac.*` in main sources.

## Conventions

- Main code targets `options.release = 17` (see `jabel.java-conventions`);
  modern Java (records, sealed types, switch expressions, text blocks) is used
  freely in the plugin's own source.
- All reflective javac access is centralized in `JavacInternals`. If you need
  another internal hook, add it there — don't scatter `Class.forName` calls.
- Synthetic methods emitted into lowered bytecode use the `$jabel$` prefix
  (e.g. `$jabel$record$equals`, `$jabel$typeSwitch$0`, `$jabel$exact$*`,
  `$jabel$priv$<hash>$`).
- The 7 `--add-opens` flags required by Jabel are duplicated in
  `JavacInternals.REQUIRED_ADD_OPENS` (canonical list, in `jabel-javac-plugin`),
  `JabelGradlePlugin.REQUIRED_ADD_OPENS`,
  `MavenCompilerConfigurator.REQUIRED_ADD_OPENS`, and
  `JabelBuildConstants.ADD_OPENS` (they ship in separate artifacts and cannot
  share code). **Keep all four lists in sync** — `AddOpensParityTest` in the
  Gradle/Maven plugin test suites asserts parity against the canonical list.
- Tests: JUnit 5 for plugin modules, JUnit 4 in `example` (runs on JDK 8).
  Compiler contract tests go through `InMemoryCompilerHarness` +
  `BytecodeAuditor` — every lowered class must pass the strict v52 audit.

## Commit style

Short imperative subject lines (see `git log`), e.g. "Support JDK 20 and JDK 21".
No conventional-commit prefix requirement.

## CI / release notes

- `.github/workflows/ci.yml` runs `./gradlew clean check` on a JDK 17/21/25
  host matrix; JDK 8/17/21/25 toolchains are provisioned by the foojay resolver.
- `.github/workflows/release.yml` runs on `v*` tag pushes and `workflow_dispatch`
  (with `dry_run` support): a `verify` -> (`publish-maven`, `github-release`)
  pipeline under `environment: release` that runs `clean check assemble`,
  publishes all artifacts to `https://repo.morphismmc.net/releases`
  (`ci-deploy` / `CI_DEPLOY_TOKEN`), creates/updates the GitHub Release with
  JARs + `SHA256SUMS.txt`, and writes `$GITHUB_STEP_SUMMARY` dashboards.
- `jitpack.yml` builds on `openjdk21` via `./gradlew publishToMavenLocal`.
- `buildSrc/` was removed — build logic lives exclusively in `build-logic`.
