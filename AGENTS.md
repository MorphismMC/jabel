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

## Repo layout

The repository is a single-artifact build: **the root project IS the published
artifact** `net.morphismmc:jabel` (`net.morphismmc.jabel.JabelPlugin`
— `javac` frontend + `lowering` ASM engine + built-in `feature` set; ASM and
`net.lenni0451:Reflect` shaded to `net.morphismmc.jabel.shaded.*`, multi-release
JAR). Plugin sources live directly in `src/` at the repository root.

| Path | Purpose |
| :--- | :--- |
| `src/main/java/net/morphismmc/jabel/` | The plugin: `JabelPlugin`, `JabelConfig`, `javac/` frontend, `feature/` modules, `lowering/` ASM engine |
| `src/test/java/` | JUnit 5 contract/boundary tests (`InMemoryCompilerHarness`, `BytecodeAuditor`, `ArchitectureBoundaryTest`) |
| `integration-tests/` | End-to-end suite compiled by JDK 25 (flagless through the shaded JAR) → `v52`, statically audited, and executed on a real Java 8 HotSpot runtime. |
| `docs/` | `architecture.md` |

## Build & test

The project builds with Gradle and the Foojay toolchain resolver — required
JDK toolchains (8, 17, 21, 25) are auto-provisioned. The **Gradle daemon itself
must run on JDK 21+** (`gradle-open-java-format` 21.x floor); test/compiler
toolchains are independent of the daemon JVM.

```shell
./gradlew clean check          # full verification: unit tests, JDK 17/21/25
                               # contract matrix, bytecode audit,
                               # real Java 8 runtime tests
./gradlew build                # assemble + check
./gradlew testJdkMatrix        # contract tests on JDK 17/21/25
./gradlew test                 # contract tests on JDK 25 (default test JVM)
./gradlew :integration-tests:test # runs JUnit 5 + v52 bytecode compliance on a Java 8 toolchain
./gradlew publishAllPublicationsToMorphismMCRepository
                               # publishes to MorphismMC Maven
                               # (requires MORPHISMMC_MAVEN_URL / NAME / TOKEN)
./gradlew publishAndReleaseToMavenCentral
                               # publishes & releases to Maven Central
                               # (ORG_GRADLE_PROJECT_mavenCentral* + signingInMemoryKey*)
```

Group comes from `gradle.properties` (`jabel.group`). `jabel.version` uses a
`-SNAPSHOT` bootstrap before the first tag (`2.0.0-SNAPSHOT`), is set to the
release target (`X.Y.Z`) by Release Please PRs, and effective development versions are
derived from git state in `build.gradle.kts` (HEAD tagged `vX.Y.Z` → `X.Y.Z`;
untagged declared target → `X.Y.Z-SNAPSHOT`; latest tag `vX.Y.Z-<pre>` →
`X.Y.Z-SNAPSHOT`; otherwise `<latest tag, patch + 1>-SNAPSHOT` via
`git describe --abbrev=0`, which keeps the configuration-cache fingerprint
stable), so no post-release bump commit exists. `-Pjabel.version=X.Y.Z` pins
verbatim (the release pipeline uses it).
Dependencies are managed in `gradle/libs.versions.toml`.
`shadowJar` produces the publishable JAR; `jar` emits an `unshaded` classifier.
All archives (`jabel`, `sources`, `javadoc`) are built reproducibly
(`isReproducibleFileOrder`, no preserved timestamps) and hashed into
`SHA256SUMS.txt` during release packaging.
The shaded JAR is exposed to `integration-tests` via the consumable `jabelShadedPlugin`
configuration (`projects.jabel` with capability `net.morphismmc:jabel-shaded-plugin`).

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

## Hard rules

- **Package DAG is enforced by `ArchitectureBoundaryTest`** (bytecode + constant
  pool scan) — see above.
- **Never import `com.sun.tools.javac.*`** in main sources — access internals
  reflectively through `JavacInternals` only. Compile-time coupling would break
  `--release 8` compilation and defeat the design.
- Synthetic members emitted into user bytecode keep the **`$jabel$` prefix** —
  tooling (and tests) rely on it.
- `InterceptingFileManager` must keep implementing `StandardJavaFileManager`
  when the delegate does (`StandardInterceptingFileManager`), or Gradle
  incremental compilation and javac integrations break.
- Phantom stubs must stay sanitized (see `PhantomStubGenerator`): clamped to
  `V1_8`, no private members, no `NestHost`/`NestMembers`/`PermittedSubclasses`,
  no inner-class entries pointing outside the stub itself. Emitting richer
  stubs drags JDK 24/25 internals into `ct.sym` lookups.
- `SafeClassWriter.getCommonSuperClass` must consult `LoweringContext`'s
  recorded hierarchy **before** `Class.forName` — user classes being compiled
  are not loadable yet.

## Key files

| File | Role |
| :--- | :--- |
| `JabelPlugin` | `com.sun.source.util.Plugin` impl (`autoStart() == true`), entry point. |
| `JabelConfig` | Immutable option model + `parse` of `-Xplugin:jabel` args. |
| `javac/JavacFrontend` | Wiring: unlock features → wrap file manager → register listener. |
| `javac/JavacInternals` | All javac reflection: `Source.Feature.minLevel` patching with ref-counted `FeatureUnlockLease`, `Preview$1` switch-map reset, `Context.ht` patching, cached `allowXxx` flag sync, `TransPatterns.target` bump for `PRIMITIVE_PATTERNS`. A `static` block probes deep access once at class-load time and runs the shaded-Reflect fallback (`Modules.openEntireModule` → private `Module.implAddOpens*`) when the probe fails — see Gotchas for the exact no-re-probe semantics. |
| `javac/InterceptingFileManager` | Phantom-symbol injection (input) + `LoweringJavaFileObject` (output). |
| `javac/PhantomStubGenerator` | Sanitized platform-class stubs cached per binary name. |
| `javac/PhantomSymbolGuard` | `TreePathScanner` producing the "Cannot directly reference …" error. |
| `javac/CompilationLifecycleListener` | Runs the guard after `ANALYZE`, records superclass/sealed metadata, closes the lease on `COMPILATION`. |
| `lowering/BytecodeLoweringPipeline` | One-pass ASM chain in `BuiltInFeatures.ALL` order (first = outermost); clamps classfile version to `V1_8`. |
| `lowering/ClassMetadata` | Pre-scan (private interface methods, `Record`/`PermittedSubclasses` attributes, ObjectMethods/SwitchBootstraps indy, `ExactConversionsSupport`, `MatchException`). |
| `feature/BuiltInFeatures` | The canonical feature list — register new features here. |

(All paths relative to `src/main/java/net/morphismmc/jabel/`.)

## Adding a new feature module

1. Create `feature/<Name>Feature implements LanguageFeature`:
   - `featureNames()` — exact `Source.Feature` enum constant names (see
     `javac/JavacInternals` docs; unknown names are skipped on older JDKs).
   - `phantomSymbols()` — binary names of platform classes the frontend must
     fake under `--release 8` (incl. `$`-nested, e.g. `java.lang.Enum$EnumDesc`).
   - Position in `BuiltInFeatures.ALL` — the list order IS the `ClassVisitor`
     chain order (first = outermost). `SwitchPatternFeature` must stay before
     `PrimitivePatternFeature` (shared `usesSwitchBootstrapsIndy` handling).
   - `needsTransformation()` — fast predicate on `ClassMetadata` (keep the
     pre-scan cheap; add flags to `ClassMetadata.Scanner` if needed).
   - `createVisitor()` — ASM visitor, or `null` for frontend-only features.
2. Register it in `BuiltInFeatures.ALL`.
3. If javac caches a boolean `allowXxx` flag for it, add the field→feature
   mapping in `JavacInternals.CACHED_ALLOW_FIELD_TO_FEATURE` (inverted flags
   follow the `DISABLE_FIELD_ALLOW_DEPRECATION_ON_IMPORT` pattern in
   `syncCachedFeatureFlags`).
4. Add forbidden output types to `BytecodeAuditor.FORBIDDEN_TYPES` and to
   `Java8ComplianceTest.FORBIDDEN_TYPES` in `integration-tests/src/test` as needed.
5. Tests: extend `JabelContractTest` (use `@EnabledForJreRange` when the syntax
   needs a newer host javac) to cover compile+audit, runtime semantics, and
   phantom-symbol rejection if applicable, and add a matching
   `net.morphismmc.jabel.it.<Feature>Fixture` + `<Feature>Test` pair in
   `integration-tests/` to prove lowered bytecode loads, verifies, and executes
   on a genuine Java 8 HotSpot runtime.
6. Update the option/module lists in `README.md` and `docs/architecture.md`.

## Testing details

- Test JVMs get the 7 `--add-opens` flags automatically (`build.gradle.kts`).
- `compileTestJava` uses an empty `annotationProcessorPath` (`prepareEmptyProcDir`)
  so the plugin-under-test isn't discovered from `compileClasspath`.
- Every compile helper that must produce valid output goes through
  `InMemoryCompilerHarness.compileAndAudit` → `BytecodeAuditor.auditJava8Strict`.
- `compileAndAudit` honors `keep-sealed-metadata` in `pluginArgs` when deciding
  whether `PermittedSubclasses` is a violation.
- Both the root project and `integration-tests` use JUnit 5.
- `integration-tests` is an isolated Gradle consumer subproject (`net.morphismmc.jabel.it`):
  - Maps 1:1 to built-in feature modules in `docs/architecture.md`: `src/main/java`
    holds `*Fixture` classes (`ModernSyntaxFixture`, `PrivateInterfaceMethodFixture`,
    `RecordFixture`, `SealedFixture`, `SwitchPatternFixture`,
    `UnnamedVariableFixture`, `PrimitivePatternFixture`,
    `FlexibleConstructorFixture`, `FlexibleMainFixture`, plus default-package
    `CompactMainFixture.java`), and `src/test/java` holds matching `*Test`
    classes plus the zero-dependency raw-classfile parser `Java8ComplianceTest`
    (keep `Java8ComplianceTest.FORBIDDEN_TYPES` in sync with
    `BytecodeAuditor.FORBIDDEN_TYPES`).
  - Compiles both `main` (`annotationProcessor`) and `test`
    (`testAnnotationProcessor`) on JDK 25 through `jabelShadedPlugin` with
    `options.release = 8` and no `--add-opens`, verifying the runtime `Reflect`
    fallback under Gradle, cross-compilation-unit binary consumption of lowered
    `main` `.class` files, and zero runtime dependencies on a genuine JDK 8
    HotSpot test launcher.
  - Spotless (`open-java-format` 21.x) is **not** applied to `integration-tests`
    because Java 25 syntax (compact source files, Markdown Javadoc) exceeds its
    parser; follow `.editorconfig` manually (UTF-8, LF, 4-space indentation,
    trailing newline).

## Conventions

- Main code targets `options.release = 17`; modern Java (records, sealed
  types, switch expressions, text blocks) is used freely in the plugin's own
  source.
- Formatting is enforced by Spotless + open-java-format (`spotlessCheck` runs
  in `check`). Run `./gradlew spotlessApply` after editing sources.
- Error Prone + NullAway run on `compileJava` (test code is exempt). All four
  packages are `@NullMarked` via `package-info.java` — unannotated types are
  non-null; use `@Nullable` (jspecify) deliberately. ASM visitor callbacks
  that may return `null` get `@Nullable` return types; visitor classes whose
  fields are populated by `visit*` callbacks suppress `NullAway.Init`.
  Deliberate idioms (enum `ordinal()` for javac's preview switchmap / `Target`
  ordering, identity `==` for javac symbol/FM matching, best-effort empty
  catches) carry targeted `@SuppressWarnings` — do not "fix" them.
- JetBrains annotations mark the non-null contracts: `@ApiStatus.Internal` on
  the `javac`/`feature`/`lowering` packages and `JabelConfig` (the public API
  is `JabelPlugin` + `-Xplugin` args only), `@Contract(pure = true)`/
  `@CheckReturnValue`/`@Unmodifiable` on pure functions and immutable
  collections. Do not add `@NotNull` — `@NullMarked` already makes it the
  default.
- All reflective javac access is centralized in `JavacInternals`. If you need
  another internal hook, add it there — don't scatter `Class.forName` calls.
- Synthetic methods emitted into lowered bytecode use the `$jabel$` prefix
  (e.g. `$jabel$record$equals`, `$jabel$typeSwitch$0`, `$jabel$exact$*`,
  `$jabel$priv$<hash>$`).
- The 7 `--add-opens` flags preferred by Jabel live in
  `JavacInternals.REQUIRED_ADD_OPENS` (for error reporting) and
  `jabelAddOpens` in the root `build.gradle.kts` (for root test JVM `jvmArgs`).
  When the flags are absent, `JavacInternals`' static initializer falls back to
  opening `jdk.compiler` at runtime via the shaded `net.lenni0451:Reflect`
  library.

## Gotchas

- `Source.Feature.minLevel` is a mutable static enum field shared JVM-wide:
  unlocking is ref-counted and restored by `FeatureUnlockLease.close()` on
  `COMPILATION` finish — never leak it. Forked javac workers isolate this, so
  `options.fork = true` remains the recommended (though no longer required)
  build-tool setup.
- Some `Source.Feature`s are *disabled* on newer JDKs (e.g.
  `DEPRECATION_ON_IMPORT` is JDK9+); `FEATURES_DISABLED_ON_JDK8` maps them to
  `JDK9` instead of `JDK8`.
- `Preview$1.$SwitchMap$…$Feature` exists only on JDKs where the preview
  machinery needs it — `loadPreviewSwitchMap` returns `null` there; don't
  require it.
- `SwitchPatternFeature` and `PrimitivePatternFeature` overlap on
  `usesSwitchBootstrapsIndy` — primitive `switch` labels need both visitors;
  their order in `BuiltInFeatures.ALL` matters (switch before primitive).
- Record `equals`/`hashCode`/`toString` helpers must reproduce JDK
  `ObjectMethods` exactly (float `compare`, `char[]` via `append(Object)`,
  simple-name stripping incl. leading digits) — `JabelContractTest` pins this.
- `JavacInternals`' static initializer probes `Context.ht` `setAccessible` once; on
  `InaccessibleObjectException` it runs the shaded-Reflect fallback
  (`net.lenni0451:Reflect` `Modules.openEntireModule`). There is **no re-probe**
  after the fallback: `missingOpensException` is thrown from `static {}` only when
  `openEntireModule` itself throws — which also poisons class initialization, so
  subsequent compilations in the same daemon surface `NoClassDefFoundError`
  instead. If the fallback silently no-ops (e.g. multi-release shading broken),
  init succeeds and the *first actual internal call* raises
  `missingOpensException` (call sites catch `InaccessibleObjectException`). Flags
  stay the primary path — the fallback uses internals hacks and must stay
  best-effort, never the only mechanism. Root `Test` JVMs run *with*
  `jabelAddOpens`; `:integration-tests` compiles flagless through Gradle (covering the
  Reflect fallback under Gradle), and `.github/workflows/ci.yml` also covers the
  raw flagless `javac --release 8 -processorpath <shadowJar>` Reflect path via
  `.github/scripts/smoke-reflect.sh` (still verify locally when changing
  `shadowJar` or `JavacInternals`).
  The shaded jar is a multi-release JAR (`Multi-Release: true` manifest +
  relocated `META-INF/versions/*`) — keep both when touching `shadowJar`.

## Commit style

We follow [Conventional Commits](https://www.conventionalcommits.org/) (e.g.,
`feat:`, `fix:`, `feat!:`, `docs:`, `build:`, `ci:`, `refactor:`, `perf:`,
`test:`, `chore:`). Commit types drive versioning and changelog generation via
**Release Please** (`release-please-config.json`).

## CI / release notes

- `.github/workflows/ci.yml` runs `./gradlew check shadowJar` plus
  `.github/scripts/smoke-reflect.sh` (flagless `javac --release 8 -processorpath
  <shadowJar>` Reflect smoke test) on a single JDK 25 host
  (`gradle/actions/setup-gradle@v4`, triggered on `main` pushes,
  `pull_request`, and `workflow_dispatch`) — the Gradle daemon needs 21+ anyway
  (`gradle-open-java-format` 21.x floor) and cross-JDK coverage comes from
  toolchains: JDK 8/17/21/25 toolchain legs (incl. `testJdk17`/`testJdk21`) are
  provisioned by the foojay resolver.
- `.github/dependabot.yml` schedules weekly grouped updates for `gradle`
  (`chore(deps)`) and `github-actions` (`ci(deps)`).
- `release-please-config.json` and `.release-please-manifest.json` drive
  Release Please (`release-type: simple`, `bootstrap-sha` anchored at
  `ad06a0be7d6f3bb41fdba149df21b4963036fe6c`, `initial-version: 2.0.0`,
  `draft: false`, updating `CHANGELOG.md` plus generic markers in
  `gradle.properties` and `README.md`).
- `.github/workflows/release.yml` runs on `main` pushes and `workflow_dispatch`
  (with `dry_run` and manual `version` recovery):
  - `release-please` runs `googleapis/release-please-action@v4` using
    `RELEASE_PLEASE_TOKEN` (falling back to `GITHUB_TOKEN`; setting a PAT
    lets `CI` trigger automatically on Release Please PRs) to maintain the
    release PR and create a published GitHub Release (`vX.Y.Z`) on merge.
    `draft: false` is required — draft releases lazily create their tag, so
    the same run's release-PR phase cannot see the just-created release and
    opens a duplicate PR re-listing every commit (release-please#1650).
  - `publish` runs under `environment: release` when `release_created == 'true'`
    (or on `workflow_dispatch`) via `.github/scripts/publish-release.sh`: checks
    out the release commit, runs `./gradlew check assemble` + `smoke-reflect.sh`,
    stages the 3 Maven JARs (`jabel`, `sources`, `javadoc`) + `SHA256SUMS.txt`,
    publishes `net.morphismmc:jabel` to both MorphismMC Maven
    (`MORPHISMMC_MAVEN_URL` / `MORPHISMMC_MAVEN_NAME` / `MORPHISMMC_MAVEN_TOKEN`)
    and Maven Central (`MAVEN_CENTRAL_USERNAME` / `MAVEN_CENTRAL_PASSWORD` +
    `SIGNING_IN_MEMORY_KEY*`), uploads assets, appends the setup/checksum
    block to the release notes, and finalizes the release via `gh release edit --draft=false`.
