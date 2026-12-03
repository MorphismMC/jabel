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
| `src/main/java/net/morphismmc/jabel/` | The plugin: `JabelPlugin`, `config/` option model, `log/` internal logger, `javac/` frontend, `feature/` modules (with `feature/record/` and `feature/pattern/`), `lowering/` ASM engine |
| `src/test/java/net/morphismmc/jabel/` | JUnit 5 contract tests (`InMemoryCompilerHarness`, `BytecodeAuditor`, `JabelContractTest`, `log/JabelLoggerTest`, `config/JabelConfigTest`, `javac/JavacAccessTest`, `javac/JavacContextTest`, `javac/JavacLogSinkTest`) |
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
`X.Y.Z-SNAPSHOT`; otherwise `<latest tag, patch + 1>-SNAPSHOT`, wrapped in a
`ValueSource` so the configuration-cache fingerprint depends only on the
resolved version string), so no post-release bump commit exists. `-Pjabel.version=X.Y.Z` pins
verbatim (the release pipeline uses it).
Dependencies are managed in `gradle/libs.versions.toml`.
`shadowJar` produces the publishable JAR; `jar` emits an `unshaded` classifier.
All archives (`jabel`, `sources`, `javadoc`) are built reproducibly
(`isReproducibleFileOrder`, no preserved timestamps) and hashed into
`SHA256SUMS.txt` during release packaging.
The shaded JAR is consumed by `integration-tests` via Shadow's built-in
`shadowRuntimeElements` variant (`projects.jabel` with `Bundling.SHADOWED`).

## Hard rules

- **Never import `com.sun.tools.javac.*`** in main sources — access internals
  dynamically through `JavacAccess` / `JavacContext` only. Jabel mutates `private final`
  fields and probes enum constants/fields that vary across JDK 17–25+ in a
  single JAR; compile-time linkage would fail verification (`NoSuchFieldError` /
  `IncompatibleClassChangeError`) across JDK versions.
- Synthetic members emitted into user bytecode keep the **`$jabel$` prefix** —
  tooling (and tests) rely on it.
- `JabelFileManager` must keep implementing `StandardJavaFileManager`
  when the delegate does (`StandardJabelFileManager`), or Gradle
  incremental compilation and javac integrations break.
- Phantom stubs must stay sanitized (see `PhantomStubGenerator`): clamped to
  `V1_8`, no private members, no `NestHost`/`NestMembers`/`PermittedSubclasses`,
  no inner-class entries pointing outside the stub itself. Emitting richer
  stubs drags JDK 24/25 internals into `ct.sym` lookups.
- `HierarchyAwareClassWriter.getCommonSuperClass` must consult `LoweringContext`'s
  recorded hierarchy **before** `Class.forName` — user classes being compiled
  are not loadable yet.

## Key files

| File | Role |
| :--- | :--- |
| `JabelPlugin` | `com.sun.source.util.Plugin` impl (`autoStart() == true`), sole public API class in root package. |
| `config/JabelConfig` | Immutable option model + `parse` of `-Xplugin:jabel` args (with `-Djabel.log` fallback). |
| `log/JabelLogger` | Zero-dependency per-compilation logger (`LogLevel`, `JabelLogger.Sink`, `{}` placeholders, lazy `Supplier`s). |
| `javac/JavacFrontend` | Wiring: unlock features → compute phantom-only packages → wrap file manager → apply patches → register listener. |
| `javac/JavacAccess` | `JavaBypass.TRUSTED_LOOKUP`-based reflective access primitives (`MethodHandle` field/method/constructor/enum helpers) without opening compiler modules. |
| `javac/JavacContext` | Per-compilation `Context` wrapper (`JavacContext.of(task)`, `FeatureHandle`) with `ClassValue`-cached core/`Target`/`Source.Feature` bindings scoped to the compiler `ClassLoader`, file-manager replacement, and lazy `Context$Factory` singleton hooks. |
| `javac/JavacLogSink` | `JabelLogger.Sink` backed by `javac`'s `Log` (`ClassValue`-cached bindings, routing `ERROR`/`WARN` to `JCDiagnostic` and `INFO`/`DEBUG`/`TRACE` to `WriterKind.NOTICE`). |
| `javac/JavacFeaturePatches` | Per-compilation `CACHED_FLAGS` (`allowXxx`), `TransPatterns.target`, and `Symtab.noModule` implicit exports (with `ClassValue`-cached bindings). |
| `javac/SourceFeatures` | `Source.Feature.minLevel` patching with ref-counted `SourceFeatures.Lease` isolated per compiler `ClassLoader` (`FeatureHandle` identity), `Preview$1` switch-map reset, `FEATURES_DISABLED_ON_JDK8`/`IMPLIED_FEATURES` maps. |
| `javac/JabelFileManager` | Phantom-symbol injection (input) + `LoweringJavaFileObject` (output). |
| `javac/PhantomStubGenerator` | Sanitized platform-class stubs cached per binary name across compilations. |
| `javac/PhantomSymbolGuard` | `TreePathScanner` producing the "Cannot directly reference …" error. |
| `javac/CompilationTaskListener` | Runs the guard after `ANALYZE`, records superclass/sealed metadata, closes the lease on `COMPILATION`. |
| `lowering/BytecodeLowerer` | Pure ASM lowering contract (`needsLowering`, `requiresFrameComputation`, `createVisitor`). |
| `lowering/LoweringPipeline` | Single-pass ASM chain over `BuiltInFeatures.lowerers()`, computing stack frames only when active lowerers request it and clamping classfile version to `V1_8`. |
| `lowering/HierarchyAwareClassWriter` | `ClassWriter` resolving common superclasses from `LoweringContext` before `Class.forName`. |
| `lowering/ClassMetadata` | Feature-agnostic pre-scan (`SKIP_CODE`) of class header, attributes, constant-pool class/type references, and method headers. |
| `feature/LanguageFeature` | Feature module contract (`featureNames`, `phantomSymbols`, optional `lowerer`). |
| `feature/BuiltInFeatures` | The canonical feature list and precomputed frontend/lowerer views — register new features here. |
| `feature/record/*` | Record lowering subsystem (`RecordFeature` + `RecordHelperEmitter`). |
| `feature/pattern/*` | Unified pattern/switch lowering subsystem (`PatternMatchingFeature`, `SwitchBootstrapEmitter`, `PrimitiveSwitchSupport`, `ExactConversionEmitter`). |

(All paths relative to `src/main/java/net/morphismmc/jabel/`.)

## Adding a new feature module

1. Create `feature/<Name>Feature implements LanguageFeature` (and `BytecodeLowerer` if it transforms bytecode) — or add pure frontend-only `Source.Feature` names to `FrontendSyntaxFeature`:
   - `featureNames()` — exact `Source.Feature` enum constant names (see
     `javac/SourceFeatures` docs; unknown names are skipped on older JDKs).
   - `phantomSymbols()` — binary names of platform classes the frontend must
     fake under `--release 8` (incl. `$`-nested, e.g. `java.lang.Enum$EnumDesc`).
   - `lowerer()` — return `this` when implementing `BytecodeLowerer`, or `null` for frontend-only features.
   - `needsLowering()` — fast predicate on generic `ClassMetadata` and `LoweringContext`
     (use `hasAttribute`, `referencesClass`, `referencesType`, `methods()`, etc.).
   - `requiresFrameComputation()` — override to `true` only if the visitor alters
     stack frames / control flow / types (default `false` avoids `COMPUTE_FRAMES` overhead).
   - `createVisitor()` — ASM visitor, or `null` when `LoweringContext` makes it a no-op.
2. Register it in `BuiltInFeatures.ALL` (visitor registration order is independent).
3. If javac caches a boolean `allowXxx` flag for it, add the field→feature
   mapping in `JavacFeaturePatches.CACHED_FLAGS` (inverted flags use
   `CachedFlag(feature, false)`).
4. `BytecodeAuditor.FORBIDDEN_TYPES` derives automatically from `BuiltInFeatures.phantomSymbols()`; add any extra forbidden types to `BytecodeAuditor` and `Java8ComplianceTest.FORBIDDEN_TYPES` in `integration-tests/src/test` as needed.
5. Tests: extend `JabelContractTest` (use `@EnabledForJreRange` when the syntax
   needs a newer host javac) to cover compile+audit, runtime semantics, and
   phantom-symbol rejection if applicable, and add a matching
   `net.morphismmc.jabel.it.<Feature>Fixture` + `<Feature>Test` pair in
   `integration-tests/` to prove lowered bytecode loads, verifies, and executes
   on a genuine Java 8 HotSpot runtime.
6. Update the option/module lists in `README.md` and `docs/architecture.md`.

## Testing details

- Test JVMs run flagless (no `--add-opens`) across JDK 17/21/25, exercising `net.lenni0451:Reflect` directly in root tests as well as `:integration-tests`.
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
    (`testAnnotationProcessor`) on JDK 25 through Shadow's `shadowRuntimeElements`
    variant (`Bundling.SHADOWED`) with `options.release = 8` and no `--add-opens`,
    verifying the shaded `Reflect` path under Gradle, cross-compilation-unit binary
    consumption of lowered `main` `.class` files, and zero runtime dependencies on
    a genuine JDK 8 HotSpot test launcher.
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
- Error Prone + NullAway run on `compileJava` (test code is exempt). All main
  packages are `@NullMarked` via `package-info.java` — unannotated types are
  non-null; use `@Nullable` (jspecify) deliberately. ASM visitor callbacks
  that may return `null` get `@Nullable` return types; visitor classes whose
  fields are populated by `visit*` callbacks suppress `NullAway.Init`.
  Deliberate idioms (enum `ordinal()` for javac's preview switchmap / `Target`
  ordering, identity `==` for javac symbol/FM matching, best-effort empty
  catches) carry targeted `@SuppressWarnings` — do not "fix" them.
- JetBrains annotations mark the non-null contracts: `@ApiStatus.Internal` is
  applied at package level on `config`, `log`, `javac`, `feature` (including
  `feature.record` and `feature.pattern`), and `lowering` via `package-info.java`
  (root `net.morphismmc.jabel` holds only `JabelPlugin`, the public API alongside
  `-Xplugin` args), `@Contract(pure = true)`/`@CheckReturnValue`/`@Unmodifiable`
  on pure functions and immutable collections. Do not add `@NotNull` —
  `@NullMarked` already makes it the default.
- All `com.sun.tools.javac.*` reflective access lives inside `net.morphismmc.jabel.javac`
  (`JavacAccess` is the sole class referencing `net.lenni0451`; `JavacContext`,
  `JavacLogSink`, and `JavacFeaturePatches` build on `JavacAccess`, never importing
  `com.sun.tools.javac.*` directly).
- Synthetic methods emitted into lowered bytecode use the `$jabel$` prefix
  (e.g. `$jabel$record$equals`, `$jabel$typeSwitch$0`, `$jabel$exact$*`,
  `$jabel$priv$<hash>$`).

## Gotchas

- `Source.Feature.minLevel` is a mutable enum field shared per compiler
  `ClassLoader`: unlocking is ref-counted per `FeatureHandle` and restored by
  `SourceFeatures.Lease.close()` on `COMPILATION` finish — never
  leak it. Forked javac workers isolate concurrent compilations, so
  `options.fork = true` remains the recommended (though no longer required)
  build-tool setup.
- Some `Source.Feature`s are *disabled* on newer JDKs (e.g.
  `DEPRECATION_ON_IMPORT` is JDK9+); `SourceFeatures.FEATURES_DISABLED_ON_JDK8` maps them to
  `JDK9` instead of `JDK8`.
- `Preview$1.$SwitchMap$…$Feature` exists only on JDKs where the preview
  machinery needs it — `JavacContext.FeatureHandle.previewSwitchCase()` returns
  `0` there and `setPreviewSwitchCase` is a no-op; don't require it.
- Record `equals`/`hashCode`/`toString` helpers must reproduce JDK
  `ObjectMethods` exactly (float `compare`, `char[]` via `append(Object)`,
  simple-name stripping incl. leading digits) — `JabelContractTest` pins this.
- `JavacAccess` uses shaded `net.lenni0451.reflect.JavaBypass.TRUSTED_LOOKUP` directly instead of opening `jdk.compiler` packages, without opening any compiler module. Root `Test` JVMs (JDK 17/21/25), `:integration-tests` (Gradle shaded consumer), and `.github/scripts/smoke-reflect.sh` (raw flagless `javac --release 8 -processorpath <shadowJar>`) all exercise this path (still verify `smoke-reflect.sh` locally when changing `shadowJar` or `JavacAccess`).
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
