# Contributing to Jabel

Thank you for your interest in contributing to Jabel! This guide covers local development setup, verification commands, architectural rules, and our commit & PR workflow.

## Prerequisites

- **Gradle Daemon JDK**: **JDK 21 or newer** (required by `gradle-open-java-format`).
- **Toolchains**: JDK 8, 17, 21, and 25 are used for compilation, cross-JDK contract testing, and real HotSpot 8 execution. Gradle's Foojay toolchain resolver provisions missing JDKs automatically.

## Building & Verification

Run the full verification suite before opening a pull request:

```shell
./gradlew clean check
```

This runs:
- Spotless formatting checks (`open-java-format`)
- Main compilation with Error Prone + NullAway
- Compiler contract tests across **JDK 17, JDK 21, and JDK 25** (`testJdkMatrix`)
- End-to-end `:integration-tests` compilation on JDK 25 → strict `v52` bytecode audit → execution on a real **Java 8** HotSpot runtime

Useful targeted commands:

```shell
./gradlew spotlessApply                 # format Java sources (run after editing code)
./gradlew test                            # contract tests on JDK 25
./gradlew testJdkMatrix                   # contract tests on JDK 17, 21, and 25
./gradlew :integration-tests:check        # Java 8 runtime tests + v52 compliance checks
```

## Code Style & Architecture Rules

- **Formatting**: Enforced via Spotless (`open-java-format`). Run `./gradlew spotlessApply` after source edits. Line endings are LF (`\n`) per `.gitattributes` and `.editorconfig`.
- **Null-safety & Static Analysis**: Main sources target Java 17 and are `@NullMarked` via `package-info.java` with Error Prone and NullAway enabled. Use JSpecify `@Nullable` intentionally and JetBrains annotations (`@ApiStatus.Internal`, `@Contract`) following existing package conventions.
- **Package DAG**:
  - No subpackage may depend upward on the root package `net.morphismmc.jabel`.
  - `net.morphismmc.jabel.config` is a pure leaf package — **never** depend on ASM, `javac`, `lowering`, or `feature`.
  - `net.morphismmc.jabel.lowering` must stay pure ASM — **never** reference `com.sun.tools.javac.*`, `com.sun.source.*`, `javac`, or `feature`.
  - `net.morphismmc.jabel.feature` (including `feature.record` and `feature.pattern`) must **never** reference `com.sun.tools.javac.*`, `com.sun.source.*`, or `javac`.
  - `net.morphismmc.jabel.javac` is the only package allowed to access `javac` internals, and **only reflectively** via `JavacAccess` / `JavacContext` (never import `com.sun.tools.javac.*`).
- **Synthetic Members**: Emitted bytecode helpers must use the `$jabel$` prefix.
- **Adding Features**: See [docs/architecture.md](docs/architecture.md) and `AGENTS.md` for the full `LanguageFeature` checklist.

## Commit Message Convention

We follow [Conventional Commits](https://www.conventionalcommits.org/). Commit messages drive versioning and release note generation in `CHANGELOG.md` and GitHub Releases via **Release Please** (`release-please-config.json`):

| Prefix | Meaning | Changelog Section |
| :--- | :--- | :--- |
| `feat:` | New language feature or user-facing capability | Features (bumps minor) |
| `fix:` | Bug fix in frontend or bytecode lowering | Bug Fixes (bumps patch) |
| `perf:` | Performance improvement | Performance (bumps patch) |
| `revert:` | Reverts a previous commit | Reverts (bumps patch) |
| `feat!:` / `BREAKING CHANGE:` | Breaking change to public API or behavior | Breaking Changes (bumps major) |
| `refactor:` / `docs:` / `test:` | Refactoring, documentation, or tests | Hidden from release notes unless breaking |
| `build:` / `ci:` / `style:` / `chore:` | Build, CI, formatting, dependencies, or maintenance | Hidden from release notes unless breaking |

Examples:
- `feat(switch-patterns): support guarded enum patterns on JDK 25`
- `fix(records): preserve primitive field order in $jabel$record$equals`
- `docs: update Maven configuration example`

## Pull Request Process

1. Fork the repository and create a branch from `main`.
2. Make focused changes with tests covering compile + audit, runtime semantics on Java 8, and phantom-symbol rejection where applicable.
3. Run `./gradlew spotlessApply` and `./gradlew clean check`.
4. Update `README.md` or `docs/` if your change affects user-facing syntax, options, or setup.
5. Open a pull request using the repository PR template with a Conventional Commit title.

## License

By contributing to Jabel, you agree that your contributions will be licensed under the [Apache License, Version 2.0](LICENSE).
