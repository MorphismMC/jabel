# AGENTS.md — example

Working notes for editing the example/verification module. Read the root
`AGENTS.md` first.

## Rules

- **Test sources must stay Java 8**: `src/test/java` is compiled with a JDK 8
  toolchain *without* Jabel (see `compileTestJava` in `build.gradle.kts`) and
  executed on Java 8 — no `var`, lambdas are fine but nothing newer, JUnit 4
  only (`libs.junit4`).
- **All feature examples live in `src/main/java`**: compiled by JDK 25 → `--release 8`
  (cross-JDK 17/21/25 compiler compatibility is verified by `:jabel-javac-plugin:testJdkMatrix`).
- Examples reference the shaded plugin through the `jabelPlugin` configuration
  (`project(":jabel-javac-plugin", configuration = "jabelShadedPlugin")`) — not
  the `jabel-gradle-plugin` DSL. This module validates the manual wiring path.
- Every class produced in `src/main/java` must pass
  `AuditJava8BytecodeTask` (`:example:auditExampleBytecode`); if you add a Java
  9+ API *call* (e.g. `List.of`) the compile will — correctly — fail under
  `--release 8`. Syntax-only features only.

## Wiring notes (`build.gradle.kts`)

- `configureJabelCompilation(25)` sets: JDK 25 toolchain compiler, `release = 8`,
  `UTF-8`, `fork`, `JabelBuildConstants.ADD_OPENS` via
  `CommandLineArgumentProvider`, and `annotationProcessorPath = jabelPlugin`.
- `testImplementation` extends `implementation` and compiles/runs against the
  lowered `main` classes.
- `compileTestJava` pins `sourceCompatibility/targetCompatibility = "8"` and a
  JDK 8 toolchain compiler; `test` pins a JDK 8 launcher — the foojay resolver
  provisions the JDK 8 toolchain automatically.

## Useful commands

```shell
./gradlew :example:test                   # runtime proof on Java 8
./gradlew :example:auditExampleBytecode   # static v52 audit + report
cat example/build/reports/jabel/bytecode-audit.txt
```

## Adding a feature demo

1. Pick the correct source set (table in `README.md`).
2. Add a `com.example.<Feature>Example` class using the syntax.
3. Cover it in `ModernFeaturesHotSpot8Test` (or a new JUnit4 test) exercising
   the *runtime behavior* — the point is proving lowered bytecode works on
   HotSpot 8, not just that it compiles.
4. Run `:example:check` — compilation, audit, and runtime all must pass.
