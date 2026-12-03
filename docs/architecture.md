# Architecture Guide

Jabel v2 replaces ByteBuddy instrumentation and AST-level desugaring with a decoupled two-stage pipeline that compiles modern Java 9–25 syntax down to strict Java 8 (`v52`) bytecode with **zero runtime dependencies**.

## Two-Stage Pipeline

1. **Thin `javac` frontend (`net.morphismmc.jabel.javac`)**
   - Centralizes all `com.sun.tools.javac.*` reflective access in `JavacInternals` using progressive module opening (standard `setAccessible` first, falling back once per named compiler `Module` to shaded `Reflect` `Modules.openEntireModule`), `ClassValue`-cached core `Context` and `Source.Feature` bindings scoped to the compiler `ClassLoader`, lazy `Context$Factory` hooks, and diagnostic/file-manager helpers. **Never import `com.sun.tools.javac.*` directly** in main sources so a single JAR stays portable across JDK 17–25+.
   - Internal logging (`net.morphismmc.jabel.log`: `JabelLogger`, `LogLevel`, `JabelLogger.Sink`) provides zero-dependency, per-compilation logging routed through `javac`'s `Log` (`ERROR` / `WARN` as structured `JCDiagnostic` compiler diagnostics, `INFO` / `DEBUG` / `TRACE` to the `WriterKind.NOTICE` stream without `Note:` prefixes or `-Werror` interference).
   - `JavacFeaturePatches` applies per-compilation `allowXxx` cached flag updates, raises `TransPatterns.target` when needed for primitive pattern switches, and exports `java.base` packages (excluding phantom-only packages) to `noModule` for compact source files.
   - Unlocks `Source.Feature` levels cleanly via reference-counted `SourceFeatures.Lease` scopes per compilation lifecycle.
   - Preserves `--release 8` (`ct.sym`) standard library API boundaries so Java 9+ library calls (such as `List.of()`, `String.isBlank()`, or `ByteBuffer.flip()` return-type mismatches) are still rejected at compile time.
   - Wraps the `JavaFileManager` in both directions via `JabelFileManager`:
     - On the input side, injects sanitized **Phantom Symbol** stubs (`java.lang.Record`, `ObjectMethods`, `SwitchBootstraps`, `MatchException`, `ExactConversionsSupport`, etc.) via `PhantomStubGenerator`'s shared cache so `javac` can type-check and emit modern bytecode under `--release 8`.
     - `PhantomSymbolGuard` (a `TreePathScanner`) blocks direct user references and phantom-only wildcard imports.
     - `CompilationTaskListener` records class hierarchy / sealed metadata per `ANALYZE` event and releases the `SourceFeatures.Lease` when compilation finishes.
     - On the output side, intercepts emitted `.class` files in-memory and runs `LoweringPipeline` before writing bytes out.

2. **Pure ASM bytecode lowering backend (`net.morphismmc.jabel.lowering` & `net.morphismmc.jabel.feature`)**
   - Uses Shadow-relocated ASM (`net.morphismmc.jabel.shaded.asm`) with zero external runtime dependencies.
   - `ClassMetadata` performs a fast `SKIP_CODE` pre-scan collecting generic classfile facts (class header, attributes, constant-pool class/type references, and method headers). `LoweringPipeline` reuses the single `ClassReader`, checks `BytecodeLowerer.needsLowering`, clamps the classfile version to `v52` (Java 8), and runs stack-map frame recomputation (`HierarchyAwareClassWriter` with `COMPUTE_FRAMES`) only when an active lowerer requests it via `requiresFrameComputation()`.
   - `LoweringContext` carries `JabelConfig` (from `net.morphismmc.jabel.config`), caches resolved superclasses (including misses), normalizes `java/lang/Record` → `java/lang/Object`, and stores sealed permitted-subclass metadata.
   - Any synthetic helper methods emitted into lowered bytecode use the `$jabel$` prefix (e.g. `$jabel$record$*`, `$jabel$typeSwitch$*`, `$jabel$exact$*`).

## Built-In Feature Modules

Each module implements `LanguageFeature` (and `BytecodeLowerer` when it transforms bytecode; multi-file lowering subsystems live in `net.morphismmc.jabel.feature.record` with `RecordHelperEmitter` and `net.morphismmc.jabel.feature.pattern` with `SwitchBootstrapEmitter`, `PrimitiveSwitchSupport`, and `ExactConversionEmitter`) under `src/main/java/net/morphismmc/jabel/feature` and is registered in `BuiltInFeatures.ALL` (order-independent):

| Module | Introduced in | Kind | Lowering behavior |
| :--- | :--- | :--- | :--- |
| `FrontendSyntaxFeature` | Java 9–25 | Frontend-only | Unlocks `var`, switch expressions, text blocks, `instanceof` pattern matching, diamond anonymous classes, effectively final try-with-resources, `@SafeVarargs` on private methods, `DEPRECATION_ON_IMPORT` suppression, unnamed variables/patterns `_` (JEP 456), and flexible constructor bodies (JEP 513). |
| `PrivateInterfaceMethodFeature` | Java 9 | Bytecode-lowered | Rewrites private interface methods to `public synthetic` interface methods and updates call sites and method handles. |
| `RecordFeature` | Java 16 | Bytecode-lowered | No `@Desugar` annotation required. Replaces `java.lang.Record` superclass with `java.lang.Object`, strips the `Record` attribute, and expands `ObjectMethods.bootstrap` `invokedynamic` calls into `$jabel$record$*` helpers with exact JDK `equals`/`hashCode`/`toString` semantics. |
| `SealedTypeFeature` | Java 17 | Bytecode-lowered | Strips the `PermittedSubclasses` attribute by default for strict Java 8 classfiles, or completes and retains it when `keep-sealed-metadata` is enabled. |
| `PatternMatchingFeature` | Java 21–25 | Bytecode-lowered | Lowers `SwitchBootstraps.typeSwitch` / `enumSwitch` `invokedynamic` sites, primitive patterns (`ExactConversionsSupport`, JEP 507) across `boolean`, `long`, `float`, `double`, and narrowing `int` into `$jabel$*` / `$jabel$exact$*` helpers, and `MatchException` to `IllegalStateException`. |
| `CompactMainFeature` | Java 25 | Bytecode-lowered | Enables compact source files and instance `main` methods (JEP 512) with implicit `java.base` package imports and Java 8 `public static void main(String[])` entry-point bridging / visibility promotion. |

Frontend-only modules already desugar to standard Java 8 bytecode inside `javac` once their `Source.Feature` gates are unlocked; bytecode-lowered modules rewrite Java 9–25 classfile attributes, superclasses, `invokedynamic` bootstraps, and entry points in-memory to valid `v52` bytecode with no runtime support library.

## Repository Modules

The repository is a single-artifact build — the **root project** is the
published `net.morphismmc:jabel` JAR (`net.morphismmc.jabel.JabelPlugin`)
combining the `javac` frontend, `lowering` ASM engine, built-in `feature` set,
and Shadow-relocated ASM + `net.lenni0451:Reflect` (`net.morphismmc.jabel.shaded.*`).

| Module | Purpose | Details |
| :--- | :--- | :--- |
| root (`src/`) | Self-contained `javac` `Plugin` JAR | this doc + root `AGENTS.md` |
| `integration-tests` | End-to-end suite compiled with JDK 25 → `v52` through the shaded JAR (flagless), statically audited, and executed on a real Java 8 HotSpot runtime | `net.morphismmc.jabel.it` (`*Fixture` / `*Test` coverage + `Java8ComplianceTest`) |

`integration-tests` keeps both `src/main/java` (`*Fixture`, plus default-package `CompactMainFixture.java`) and `src/test/java` (`*Test` and the zero-dependency `Java8ComplianceTest`) so Gradle exercises both `annotationProcessor` and `testAnnotationProcessor`, cross-compilation-unit consumption of already-lowered `.class` files, and the shaded `Reflect` access path under Gradle.

## Building & Verification

See [CONTRIBUTING.md](../CONTRIBUTING.md#building--verification) for local prerequisites, the cross-JDK verification matrix (`./gradlew clean check`), and contributor guidelines.
