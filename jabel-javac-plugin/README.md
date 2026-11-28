# jabel-javac-plugin

The self-contained `javac` plugin JAR at the heart of Jabel v2. It registers as
`net.morphismmc.jabel.JabelPlugin` (via `META-INF/services/com.sun.source.util.Plugin`),
auto-starts on `-processorpath`, and compiles Java 9–25 syntax down to strict
Java 8 (`v52`) bytecode with **zero runtime dependencies** — the ASM dependency
is shaded to `net.morphismmc.jabel.shaded.asm`.

## Architecture

Three packages form an acyclic DAG, enforced by `ArchitectureBoundaryTest`:

```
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

- **`javac` package** — `JavacInternals` centralizes all reflective access to
  `com.sun.tools.javac.*`: reference-counted `Source.Feature` unlocking
  (`FeatureUnlockLease`), `Context`/`JavaFileManager` retrieval and patching,
  cached `allowXxx` flag sync, and `TransPatterns` target override.
  `InterceptingFileManager` wraps the file manager in both directions:
  injects sanitized *Phantom Symbol* stubs (`java.lang.Record`,
  `SwitchBootstraps`, `MatchException`, `ExactConversionsSupport`, …) on the
  input side, and runs the lowering pipeline on `.class` output in-memory.
  `PhantomSymbolGuard` rejects direct user references to phantom symbols, and
  `CompilationLifecycleListener` records type metadata per `ANALYZE` event and
  releases the feature lease at `COMPILATION` end.
- **`lowering` package** — pure ASM. `ClassMetadata` pre-scans each class,
  `BytecodeLoweringPipeline` chains the active feature visitors in `order()` +
  clamps the classfile version, `SafeClassWriter` resolves common superclasses
  from recorded user hierarchy before falling back to `Class.forName`.
  `LoweringContext` carries `JabelConfig`, sealed permitted-subclass info, and
  the known-class hierarchy.
- **`feature` package** — `LanguageFeature` implementations registered in
  `BuiltInFeatures`. Each feature declares the `Source.Feature` enum names it
  unlocks, the phantom symbols it needs, a fast `needsTransformation` predicate,
  and optionally an ASM `ClassVisitor`.

## Feature modules

| ID | Introduced in | What it does |
| :--- | :--- | :--- |
| `modern-syntax` | 9 | Frontend-only unlocks: `var`, switch expressions, text blocks, `instanceof` patterns, diamond anon classes, effectively-final TWR, `@SafeVarargs` on private methods, `DEPRECATION_ON_IMPORT` suppression, local enums / static inner members. |
| `unnamed-variables` | 22 | Frontend-only unlock of `_` (JEP 456). |
| `flexible-constructors` | 25 | Frontend-only unlock of statements before `super()`/`this()` (JEP 513). |
| `private-interface-methods` | 9 | Rewrites private interface methods to `public synthetic` + fixes call sites/handles. |
| `records` | 16 | Replaces `java.lang.Record` superclass with `Object`, strips `Record` attribute, expands `ObjectMethods.bootstrap` indy into `$jabel$record$*` helpers with exact JDK semantics. |
| `sealed` | 17 | Strips `PermittedSubclasses` (default) or completes it from context (`keep-sealed-metadata`). |
| `switch-patterns` | 21 | Lowers `typeSwitch`/`enumSwitch` indy into `$jabel$*` static helpers (record patterns, guards, enum/String/primitive selectors); `MatchException` → `IllegalStateException`. |
| `primitive-patterns` | 25 | Unlocks JEP 507 and lowers `ExactConversionsSupport` calls into `$jabel$exact$*` helpers. |
| `compact-main` | 25 | Enables JEP 512 compact source files (`java.base` implicit imports) and synthesizes/promotes `public static void main(String[])` entry-point bridges. |

## Plugin options (`-Xplugin:jabel ...`)

| Option | Effect |
| :--- | :--- |
| `disable=<id1,id2>` | Disable feature modules by ID (see table above). |
| `keep-sealed-metadata` / `keep-sealed-metadata=true` | Preserve `PermittedSubclasses` instead of stripping it. |
| `debug` / `debug=true` | Print the `Jabel v2 initialized ...` banner. |
| `target=<n>` | Lowering target release (default `8`, must be `>= 8`). Features whose `minTarget()` exceeds the target are skipped. |

Unknown options fail fast with `IllegalArgumentException`.

## Usage

Normally consumed through `jabel-gradle-plugin` or `jabel-maven-plugin`. Direct
use requires `--release 8`, `fork`, the seven `-J--add-opens` flags, and the JAR
on `-processorpath` — see [docs/configuration.md](../docs/configuration.md) for a full `javac` command line.

## Building

```shell
./gradlew :jabel-javac-plugin:shadowJar   # artifacts: shadowJar (default) +
                                        # jar with `unshaded` classifier
./gradlew :jabel-javac-plugin:test            # contract tests on JDK 25
./gradlew :jabel-javac-plugin:testJdkMatrix   # JDK 17 + 21 + 25
```

The shaded JAR is also exposed to sibling builds via the consumable
`jabelShadedPlugin` configuration. Tests run with all 7 `--add-opens` flags and
prevent javac from falling back to `compileClasspath` for `Plugin` services via
an empty `annotationProcessorPath`.

## Tests

- `InMemoryCompilerHarness` — compiles sources in-memory with Jabel active.
- `BytecodeAuditor` — strict v52 static audit (versions, attributes, constant
  pool, forbidden `java.lang.Record`/`SwitchBootstraps`/… references).
- `JabelContractTest` — end-to-end semantics per feature, incl. JRE-gated
  (`@EnabledForJreRange`) Java 21/22/25 cases.
- `ArchitectureBoundaryTest` — bytecode-level package DAG enforcement.
