# Changelog

## [3.0.0](https://github.com/morphismx/jabel/compare/v2.0.0...v3.0.0) (2026-12-03)


### ⚠ BREAKING CHANGES

* Migrated coordinates and packages from com.github.bsideup to net.morphismmc, replaced ByteBuddy/AST desugaring with a javac frontend + ASM lowering pipeline, and require JDK 17+ to compile.

### Features

* rewrite Jabel v2 with ASM bytecode lowering under net.morphismmc ([161acae](https://github.com/morphismx/jabel/commit/161acaee87231a917b85d8ba47a1c3d3faad99de))


### Bug Fixes

* **ci:** run on a single JDK 25 host ([895ac5d](https://github.com/morphismx/jabel/commit/895ac5dc875c9773f452bac54d1501b2aca17bda))
* **test:** select JDK-compatible source in Gradle and Maven plugin tests ([947156d](https://github.com/morphismx/jabel/commit/947156df95c069db8d8395613337a0b6a7077a94))

## 2.0.0 (2026-12-03)


### ⚠ BREAKING CHANGES

* Migrated coordinates and packages from com.github.bsideup to net.morphismmc, replaced ByteBuddy/AST desugaring with a javac frontend + ASM lowering pipeline, and require JDK 17+ to compile.

### Features

* rewrite Jabel v2 with ASM bytecode lowering under net.morphismmc ([161acae](https://github.com/morphismx/jabel/commit/161acaee87231a917b85d8ba47a1c3d3faad99de))


### Bug Fixes

* **ci:** run on a single JDK 25 host ([895ac5d](https://github.com/morphismx/jabel/commit/895ac5dc875c9773f452bac54d1501b2aca17bda))
* **test:** select JDK-compatible source in Gradle and Maven plugin tests ([947156d](https://github.com/morphismx/jabel/commit/947156df95c069db8d8395613337a0b6a7077a94))
