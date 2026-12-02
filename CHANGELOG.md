# Changelog

All notable changes to Jabel (`net.morphismmc:jabel`) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
Generated with [git-cliff](https://git-cliff.org/) using `cliff.toml`.

## [2.0.0](https://github.com/morphismx/jabel/releases/tag/v2.0.0) (2026-12-02)

### Breaking Changes

- Rewrite Jabel v2 with ASM bytecode lowering under net.morphismmc ([161acae](https://github.com/morphismx/jabel/commit/161acaee87231a917b85d8ba47a1c3d3faad99de))


### Features

- Rewrite Jabel v2 with ASM bytecode lowering under net.morphismmc ([161acae](https://github.com/morphismx/jabel/commit/161acaee87231a917b85d8ba47a1c3d3faad99de))


### Bug Fixes

- **ci**: Run on a single JDK 25 host ([895ac5d](https://github.com/morphismx/jabel/commit/895ac5dc875c9773f452bac54d1501b2aca17bda))
- **test**: Select JDK-compatible source in Gradle and Maven plugin tests ([947156d](https://github.com/morphismx/jabel/commit/947156df95c069db8d8395613337a0b6a7077a94))


### Documentation

- Streamline README and add architecture, feature, and configuration docs ([7955fe6](https://github.com/morphismx/jabel/commit/7955fe67053f15a33a1a02ccd4afb5872049bd6f))


### Dependencies

- Bump gradle-wrapper from 9.9.0 to 9.9.3 ([#8](https://github.com/morphismx/jabel/pull/8))

Bumps [gradle-wrapper](https://github.com/gradle/gradle) from 9.9.0 to 9.9.3.
- [Release notes](https://github.com/gradle/gradle/releases)
- [Commits](https://github.com/gradle/gradle/compare/v9.9.0...v9.9.3)

---
updated-dependencies:
- dependency-name: gradle-wrapper
  dependency-version: 9.9.3
  dependency-type: direct:production
  update-type: version-update:semver-patch
...

Signed-off-by: dependabot[bot] <support@github.com>
Co-authored-by: dependabot[bot] <49699333+dependabot[bot]@users.noreply.github.com> ([9cefa3b](https://github.com/morphismx/jabel/commit/9cefa3b974cad730df75426d9557d811bf4258f7))
- Bump org.codehaus.plexus:plexus-utils from 3.5.1 to 4.2.0 ([#6](https://github.com/morphismx/jabel/pull/6))

Bumps [org.codehaus.plexus:plexus-utils](https://github.com/codehaus-plexus/plexus-utils) from 3.5.1 to 4.2.0.
- [Release notes](https://github.com/codehaus-plexus/plexus-utils/releases)
- [Commits](https://github.com/codehaus-plexus/plexus-utils/compare/plexus-utils-3.5.1...plexus-utils-4.2.0)

---
updated-dependencies:
- dependency-name: org.codehaus.plexus:plexus-utils
  dependency-version: 4.2.0
  dependency-type: direct:production
  update-type: version-update:semver-major
...

Signed-off-by: dependabot[bot] <support@github.com>
Co-authored-by: dependabot[bot] <49699333+dependabot[bot]@users.noreply.github.com>
Co-authored-by: Gate Guardian <gateguardian@qq.com> ([6583e13](https://github.com/morphismx/jabel/commit/6583e135b1671d5c0dc16cc8d7f647b828fe1efe))
- Bump asm from 9.9 to 9.11.1 ([#2](https://github.com/morphismx/jabel/pull/2))

Bumps `asm` from 9.9 to 9.11.1.

Updates `org.ow2.asm:asm` from 9.9 to 9.11.1

Updates `org.ow2.asm:asm-commons` from 9.9 to 9.11.1

---
updated-dependencies:
- dependency-name: org.ow2.asm:asm
  dependency-version: 9.11.1
  dependency-type: direct:production
  update-type: version-update:semver-minor
- dependency-name: org.ow2.asm:asm-commons
  dependency-version: 9.11.1
  dependency-type: direct:production
  update-type: version-update:semver-minor
...

Signed-off-by: dependabot[bot] <support@github.com>
Co-authored-by: dependabot[bot] <49699333+dependabot[bot]@users.noreply.github.com> ([03597c0](https://github.com/morphismx/jabel/commit/03597c056573760d92b2ea1d492393990f610ff6))
- Bump com.gradleup.shadow from 9.2.2 to 9.6.1 ([#3](https://github.com/morphismx/jabel/pull/3))

Bumps [com.gradleup.shadow](https://github.com/GradleUp/shadow) from 9.2.2 to 9.6.1.
- [Release notes](https://github.com/GradleUp/shadow/releases)
- [Changelog](https://github.com/GradleUp/shadow/blob/main/CHANGELOG.md)
- [Commits](https://github.com/GradleUp/shadow/compare/9.2.2...9.6.1)

---
updated-dependencies:
- dependency-name: com.gradleup.shadow
  dependency-version: 9.6.1
  dependency-type: direct:production
  update-type: version-update:semver-minor
...

Signed-off-by: dependabot[bot] <support@github.com>
Co-authored-by: dependabot[bot] <49699333+dependabot[bot]@users.noreply.github.com> ([ef31b14](https://github.com/morphismx/jabel/commit/ef31b14d841013600ed4fcfb64fa6157a58a7124))
- Bump org.apache.maven.plugin-tools:maven-plugin-annotations from 3.15.1 to 3.16.0 ([#7](https://github.com/morphismx/jabel/pull/7))

* Bump org.apache.maven.plugin-tools:maven-plugin-annotations

Bumps [org.apache.maven.plugin-tools:maven-plugin-annotations](https://github.com/apache/maven-plugin-tools) from 3.15.1 to 3.16.0.
- [Release notes](https://github.com/apache/maven-plugin-tools/releases)
- [Commits](https://github.com/apache/maven-plugin-tools/compare/maven-plugin-tools-3.15.1...maven-plugin-tools-3.16.0)

---
updated-dependencies:
- dependency-name: org.apache.maven.plugin-tools:maven-plugin-annotations
  dependency-version: 3.16.0
  dependency-type: direct:production
  update-type: version-update:semver-minor
...

Signed-off-by: dependabot[bot] <support@github.com>

* Update Maven and Maven Plugin Annotations versions

Updated Maven and Maven Plugin Annotations versions.

---------

Signed-off-by: dependabot[bot] <support@github.com>
Co-authored-by: dependabot[bot] <49699333+dependabot[bot]@users.noreply.github.com>
Co-authored-by: Gate Guardian <gateguardian@qq.com> ([38a9282](https://github.com/morphismx/jabel/commit/38a9282a81edc1f97d5c00926ffac96f41c1e4a4))
- Bump maven from 3.9.9 to 3.10.2

Bumps `maven` from 3.9.9 to 3.10.2.

Updates `org.apache.maven:maven-plugin-api` from 3.9.9 to 3.10.2
- [Release notes](https://github.com/apache/maven/releases)
- [Commits](https://github.com/apache/maven/compare/maven-3.9.9...maven-3.10.2)

Updates `org.apache.maven:maven-core` from 3.9.9 to 3.10.2

---
updated-dependencies:
- dependency-name: org.apache.maven:maven-plugin-api
  dependency-version: 3.10.2
  dependency-type: direct:production
  update-type: version-update:semver-minor
- dependency-name: org.apache.maven:maven-core
  dependency-version: 3.10.2
  dependency-type: direct:production
  update-type: version-update:semver-minor
...

Signed-off-by: dependabot[bot] <support@github.com> ([4f7c6ee](https://github.com/morphismx/jabel/commit/4f7c6eea911d023e7d806fc2ab73ca8d411ed756))


### Build & CI

- Collapse modules into a single artifact and fix lowering pipeline defects ([0e9721e](https://github.com/morphismx/jabel/commit/0e9721e2d13e57a082771c8bc4c398da1eb8a14e))
- Restructure build-logic convention plugins and normalize repo files ([55ad38f](https://github.com/morphismx/jabel/commit/55ad38f60fb79bee43a519ec4e126687d9b2da51))
- Configure JDK matrix verification and Maven/GitHub Release pipeline ([a6460e5](https://github.com/morphismx/jabel/commit/a6460e526e3d31a5395eea5a90b4c3ee2c488411))


### Miscellaneous

- Streamline contribution and release workflows ([7e73808](https://github.com/morphismx/jabel/commit/7e73808aadb487f4d7f153091ab220ca0f4f51a8))


