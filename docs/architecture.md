# Architecture & Contributor Guide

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

## Repository Modules

The repository is a single-artifact build — the **root project** is the
published `net.morphismmc:jabel` JAR (`net.morphismmc.jabel.JabelPlugin`)
combining the `javac` frontend, `lowering` ASM engine, built-in `feature` set,
and Shadow-relocated ASM + `net.lenni0451:Reflect` (`net.morphismmc.jabel.shaded.*`).

| Module | Purpose | Details |
| :--- | :--- | :--- |
| root (`src/`) | Self-contained `javac` `Plugin` JAR | this doc + root `AGENTS.md` |
| `example` | End-to-end sample compiled with JDK 25 → `v52`, statically audited, and executed on a real Java 8 HotSpot runtime | [Module README](../example/README.md) |

## Building & Cross-JDK Verification Matrix

Run all contract tests across **JDK 17**, **JDK 21**, and **JDK 25**, strict `v52` bytecode auditing, and real **HotSpot Java 8** runtime tests with:

```shell
./gradlew clean check
```

Targeted verification tasks:

```shell
./gradlew testJdkMatrix                       # contract tests on JDK 17, 21, and 25
./gradlew test                                # contract tests on JDK 25
./gradlew :example:test                       # JUnit 4 suite executed on a Java 8 HotSpot toolchain
./gradlew :example:auditExampleBytecode       # static v52 bytecode audit of example output
```
