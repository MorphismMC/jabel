# AGENTS.md — jabel-javac-plugin

Working notes for editing the compiler plugin. Read the root `AGENTS.md` first.

## Hard rules

- **Package DAG is enforced by `ArchitectureBoundaryTest`** (bytecode + constant
  pool scan): `lowering` is pure ASM; `feature` may not touch `com.sun.tools.javac.*`
  or `com.sun.source.*` or `javac`; `javac` may not touch `feature`.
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
| `javac/JavacInternals` | All javac reflection: `Source.Feature.minLevel` patching with ref-counted `FeatureUnlockLease`, `Preview$1` switch-map reset, `Context.ht` patching, cached `allowXxx` flag sync, `TransPatterns.target` bump for `PRIMITIVE_PATTERNS`. |
| `javac/InterceptingFileManager` | Phantom-symbol injection (input) + `LoweringJavaFileObject` (output). |
| `javac/PhantomStubGenerator` | Sanitized platform-class stubs cached per binary name. |
| `javac/PhantomSymbolGuard` | `TreePathScanner` producing the "Cannot directly reference …" error. |
| `javac/CompilationLifecycleListener` | Runs the guard after `ANALYZE`, records superclass/sealed metadata, closes the lease on `COMPILATION`. |
| `lowering/BytecodeLoweringPipeline` | One-pass ASM chain ordered by `LanguageFeature.order()`; `toAsmClassVersion`. |
| `lowering/ClassMetadata` | Pre-scan (private interface methods, `Record`/`PermittedSubclasses` attributes, ObjectMethods/SwitchBootstraps indy, `ExactConversionsSupport`, `MatchException`). |
| `feature/BuiltInFeatures` | The canonical feature list — register new features here. |

## Adding a new feature module

1. Create `feature/<Name>Feature implements LanguageFeature`:
   - `id()` — kebab-case, used by `disable=` in all three integrations.
   - `featureNames()` — exact `Source.Feature` enum constant names (see
     `javac/JavacInternals` docs; unknown names are skipped on older JDKs).
   - `phantomSymbols()` — binary names of platform classes the frontend must
     fake under `--release 8` (incl. `$`-nested, e.g. `java.lang.Enum$EnumDesc`).
   - `order()` — visitor chain priority (existing: 10/20/30 frontend-only,
     100 private-if-methods, 200 records, 300 sealed, 400 switch, 450 primitive).
   - `needsTransformation()` — fast predicate on `ClassMetadata` (keep the
     pre-scan cheap; add flags to `ClassMetadata.Scanner` if needed).
   - `createVisitor()` — ASM visitor, or `null` for frontend-only features.
2. Register it in `BuiltInFeatures.ALL`.
3. If javac caches a boolean `allowXxx` flag for it, add the field→feature
   mapping in `JavacInternals.CACHED_ALLOW_FIELD_TO_FEATURE` (or
   `CACHED_DISABLE_FIELD_TO_FEATURE` for inverted flags).
4. Add forbidden output types to `BytecodeAuditor.FORBIDDEN_TYPES` and to
   `JabelBuildConstants.FORBIDDEN_JAVA9_TOKENS` (example audit) as needed.
5. Tests: extend `JabelContractTest` (use `@EnabledForJreRange` when the syntax
   needs a newer host javac). Cover: compile+audit, runtime semantics,
   `disable=<id>` rejection, and phantom-symbol rejection if applicable.
6. Update the option/module lists in `README.md`, `docs/features.md`,
   `docs/configuration.md`, module `README.md`, `JabelExtension` docs, and Maven
   plugin docs.

## Testing

```shell
./gradlew :jabel-javac-plugin:test            # JDK 25
./gradlew :jabel-javac-plugin:testJdk17       # JDK 17
./gradlew :jabel-javac-plugin:testJdk21       # JDK 21
./gradlew :jabel-javac-plugin:testJdkMatrix   # all three
```

- Test JVMs get the 7 `--add-opens` flags automatically (`build.gradle.kts`).
- `compileTestJava` uses an empty `annotationProcessorPath` (`prepareEmptyProcDir`)
  so the plugin-under-test isn't discovered from `compileClasspath`.
- Every compile helper that must produce valid output goes through
  `InMemoryCompilerHarness.compileAndAudit` → `BytecodeAuditor.auditJava8Strict`.
- `compileAndAudit` honors `keep-sealed-metadata` in `pluginArgs` when deciding
  whether `PermittedSubclasses` is a violation.

## Gotchas

- `Source.Feature.minLevel` is a mutable static enum field shared JVM-wide:
  unlocking is ref-counted and restored by `FeatureUnlockLease.close()` on
  `COMPILATION` finish — never leak it. Forked javac workers isolate this; the
  Gradle/Maven plugins enforce `fork`.
- Some `Source.Feature`s are *disabled* on newer JDKs (e.g.
  `DEPRECATION_ON_IMPORT` is JDK9+); `FEATURES_DISABLED_ON_JDK8` maps them to
  `JDK9` instead of `JDK8`.
- `Preview$1.$SwitchMap$…$Feature` exists only on JDKs where the preview
  machinery needs it — `loadPreviewSwitchMap` returns `null` there; don't
  require it.
- `SwitchPatternFeature` and `PrimitivePatternFeature` overlap on
  `usesSwitchBootstrapsIndy` — primitive `switch` labels need both visitors;
  ordering (400 < 450) matters.
- Record `equals`/`hashCode`/`toString` helpers must reproduce JDK
  `ObjectMethods` exactly (float `compare`, `char[]` via `append(Object)`,
  simple-name stripping incl. leading digits) — `JabelContractTest` pins this.
- `--add-opens` list lives in `JavacInternals.REQUIRED_ADD_OPENS` (canonical)
  and is duplicated in the Gradle plugin, Maven plugin, and
  `JabelBuildConstants` — keep all four synchronized; the Gradle/Maven
  `AddOpensParityTest`s verify parity against this list (see root `AGENTS.md`).
