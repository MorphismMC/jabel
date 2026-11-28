# Supported Language Features & Lowering

Jabel allows writing Java 9–25 language syntax while targeting strict Java 8 (`v52`) classfiles with zero runtime dependencies.

## Built-In Feature Modules

Each feature is implemented as a `LanguageFeature` in `jabel-javac-plugin` and can be selectively disabled via `disable=<id1,id2>` (or `disabledModules` in Gradle/Maven).

| ID | Introduced in | Lowering behavior |
| :--- | :--- | :--- |
| `modern-syntax` | Java 9–16 | Frontend-only unlocks: `var`, switch expressions, text blocks, `instanceof` pattern matching, diamond anonymous classes, effectively final try-with-resources, `@SafeVarargs` on private methods, `DEPRECATION_ON_IMPORT` suppression, and local enums / static inner members. |
| `private-interface-methods` | Java 9 | Rewrites private interface methods to `public synthetic` interface methods and updates call sites and method handles. |
| `records` | Java 16 | No `@Desugar` annotation required. Replaces `java.lang.Record` superclass with `java.lang.Object`, strips the `Record` attribute, and expands `ObjectMethods.bootstrap` invokedynamic calls into `$jabel$record$*` helpers with exact JDK `equals`/`hashCode`/`toString` semantics. |
| `sealed` | Java 17 | Strips the `PermittedSubclasses` attribute by default for strict Java 8 classfiles, or completes and retains it when `keep-sealed-metadata` is enabled. |
| `switch-patterns` | Java 21 | Lowers `SwitchBootstraps.typeSwitch` and `enumSwitch` invokedynamic sites into synthetic `$jabel$*` static helper methods (supporting record patterns, guards, and enum/`String`/primitive selectors), and lowers `MatchException` to `IllegalStateException`. |
| `unnamed-variables` | Java 22 | Frontend-only unlock of unnamed variables and patterns `_` (JEP 456). |
| `primitive-patterns` | Java 25 | Unlocks primitive types in `instanceof` and `switch` patterns (JEP 507) across `boolean`, `long`, `float`, `double`, and narrowing `int`, and lowers `ExactConversionsSupport` calls into self-contained Java 8 arithmetic helpers (`$jabel$exact$*`). |
| `flexible-constructors` | Java 25 | Frontend-only unlock of statements before `super(...)` / `this(...)` in constructors (JEP 513). |
| `compact-main` | Java 25 | Enables compact source files and instance `main` methods (JEP 512) with implicit `java.base` package imports and Java 8 `public static void main(String[])` entry-point bridging / visibility promotion. |

## Lowering Highlights

- **Frontend-only features** (`modern-syntax`, `unnamed-variables`, `flexible-constructors`) already desugar to standard Java 8 bytecode instructions inside `javac` once the corresponding `Source.Feature` gates are unlocked.
- **Bytecode-lowered features** (`private-interface-methods`, `records`, `sealed`, `switch-patterns`, `primitive-patterns`, `compact-main`) rewrite Java 9–25 classfile attributes, superclasses, `invokedynamic` bootstraps, and entry points in-memory to valid `v52` bytecode with no runtime support library.

## Standard Library API Safety (`--release 8`)

Jabel unlocks compiler **syntax** levels while keeping `--release 8` (`ct.sym`) active. Standard library APIs introduced in Java 9+ (such as `List.of()`, `String.isBlank()`, or `ByteBuffer.flip()` covariant return-type changes) are still rejected at compile time so your compiled artifacts remain safe to run on Java 8.
