# Architecture Guide

Jabel v2 replaces ByteBuddy instrumentation and AST-level desugaring with a decoupled two-stage pipeline that compiles modern Java 9–25 syntax down to strict Java 8 (`v52`) bytecode with **zero runtime dependencies**.

## Two-Stage Pipeline

1. **Thin `javac` frontend (`net.morphismmc.jabel.javac`)**
   - Centralizes all reflective access to `com.sun.tools.javac.*` in `JavacInternals` (no compile-time imports of `com.sun.tools.javac.*`, no ByteBuddy or runtime agents).
   - Unlocks `Source.Feature` levels cleanly via reference-counted `FeatureUnlockLease` scopes per compilation lifecycle and syncs cached `allowXxx` flags.
   - Preserves `--release 8` (`ct.sym`) standard library API boundaries so Java 9+ library calls (such as `List.of()`, `String.isBlank()`, or `ByteBuffer.flip()` return-type mismatches) are still rejected at compile time.
   - Wraps the `JavaFileManager` in both directions via `InterceptingFileManager`:
     - On the input side, injects sanitized **Phantom Symbol** stubs (`java.lang.Record`, `ObjectMethods`, `SwitchBootstraps`, `MatchException`, `ExactConversionsSupport`, etc.) so `javac` can type-check and emit modern bytecode under `--release 8`.
     - `PhantomSymbolGuard` (a `TreePathScanner`) blocks direct user references to those phantom symbols.
     - `CompilationLifecycleListener` records class hierarchy metadata per `ANALYZE` event and releases the `FeatureUnlockLease` when compilation finishes.
     - On the output side, intercepts emitted `.class` files in-memory and runs the ASM lowering pipeline before writing bytes out.

2. **Pure ASM bytecode lowering backend (`net.morphismmc.jabel.lowering` & `net.morphismmc.jabel.feature`)**
   - Strictly isolated from `com.sun.tools.javac.*`, `com.sun.source.*`, and the `javac` frontend package (enforced at the bytecode level by `ArchitectureBoundaryTest`).
   - Uses Shadow-relocated ASM (`net.morphismmc.jabel.shaded.asm`) with zero external runtime dependencies.
   - `ClassMetadata` pre-scans each class, `BytecodeLoweringPipeline` chains active `LanguageFeature` visitors in `BuiltInFeatures.ALL` registration order and clamps the classfile version (default `v52` / Java 8), and `SafeClassWriter` resolves common superclasses from recorded user hierarchy before falling back to `Class.forName`.
   - `LoweringContext` carries `JabelConfig`, sealed permitted-subclass metadata, and the known-class hierarchy.
   - Any synthetic helper methods emitted into lowered bytecode use the `$jabel$` prefix (e.g. `$jabel$record$*`, `$jabel$typeSwitch$*`, `$jabel$exact$*`).

## Package Dependency DAG

Three packages inside `jabel` form an acyclic DAG enforced by `ArchitectureBoundaryTest`:

```text
net.morphismmc.jabel            JabelPlugin, JabelConfig
        │
        ▼
net.morphismmc.jabel.javac      Thin javac frontend (reflective)
        │
        ▼
net.morphismmc.jabel.feature    Built-in language feature modules
        │
        ▼
net.morphismmc.jabel.lowering   Pure ASM lowering engine
```

## Built-In Feature Modules

Each module implements `LanguageFeature` in `src/main/java/net/morphismmc/jabel/feature` and is registered in `BuiltInFeatures.ALL` in `ClassVisitor` chain order (first = outermost; `SwitchPatternFeature` must precede `PrimitivePatternFeature`):

| Module | Introduced in | Kind | Lowering behavior |
| :--- | :--- | :--- | :--- |
| `ModernSyntaxFeature` | Java 9–16 | Frontend-only | Unlocks `var`, switch expressions, text blocks, `instanceof` pattern matching, diamond anonymous classes, effectively final try-with-resources, `@SafeVarargs` on private methods, `DEPRECATION_ON_IMPORT` suppression, and local enums / static inner members. |
| `PrivateInterfaceMethodFeature` | Java 9 | Bytecode-lowered | Rewrites private interface methods to `public synthetic` interface methods and updates call sites and method handles. |
| `RecordFeature` | Java 16 | Bytecode-lowered | No `@Desugar` annotation required. Replaces `java.lang.Record` superclass with `java.lang.Object`, strips the `Record` attribute, and expands `ObjectMethods.bootstrap` `invokedynamic` calls into `$jabel$record$*` helpers with exact JDK `equals`/`hashCode`/`toString` semantics. |
| `SealedFeature` | Java 17 | Bytecode-lowered | Strips the `PermittedSubclasses` attribute by default for strict Java 8 classfiles, or completes and retains it when `keep-sealed-metadata` is enabled. |
| `SwitchPatternFeature` | Java 21 | Bytecode-lowered | Lowers `SwitchBootstraps.typeSwitch` and `enumSwitch` `invokedynamic` sites into synthetic `$jabel$*` static helper methods (supporting record patterns, guards, and enum/`String`/primitive selectors), and lowers `MatchException` to `IllegalStateException`. |
| `PrimitivePatternFeature` | Java 25 | Bytecode-lowered | Unlocks primitive types in `instanceof` and `switch` patterns (JEP 507) across `boolean`, `long`, `float`, `double`, and narrowing `int`, and lowers `ExactConversionsSupport` calls into self-contained Java 8 arithmetic helpers (`$jabel$exact$*`). |
| `UnnamedVariableFeature` | Java 22 | Frontend-only | Unlocks unnamed variables and patterns `_` (JEP 456). |
| `FlexibleConstructorFeature` | Java 25 | Frontend-only | Unlocks statements before `super(...)` / `this(...)` in constructors (JEP 513). |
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
| `integration-tests` | End-to-end suite compiled with JDK 25 → `v52` through the shaded JAR (flagless), statically audited, and executed on a real Java 8 HotSpot runtime | `net.morphismmc.jabel.it` (1:1 `*Fixture` / `*Test` per feature module + `Java8ComplianceTest`) |

`integration-tests` keeps both `src/main/java` (`*Fixture`, plus default-package `CompactMainFixture.java`) and `src/test/java` (`*Test` and the zero-dependency `Java8ComplianceTest`) so Gradle exercises both `annotationProcessor` and `testAnnotationProcessor`, cross-compilation-unit consumption of already-lowered `.class` files, and the runtime `Reflect` module-opening fallback.

## Building & Verification

See [CONTRIBUTING.md](../CONTRIBUTING.md#building--verification) for local prerequisites, the cross-JDK verification matrix (`./gradlew clean check`), and contributor guidelines.
