{
  description = "Jabel — javac plugin development environment";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs =
    { self, nixpkgs }:
    let
      systems = [
        "x86_64-linux"
        "aarch64-linux"
        "x86_64-darwin"
        "aarch64-darwin"
      ];
      forAllSystems = nixpkgs.lib.genAttrs systems;
    in
    {
      devShells = forAllSystems (
        system:
        let
          pkgs = nixpkgs.legacyPackages.${system};
          # The Gradle toolchain matrix (see build.gradle.kts / AGENTS.md):
          # daemon on 21+, contract tests on 17/21/25, integration tests on 25
          # compiling to v52 verified on a real JDK 8 runtime.
          jdks = [
            pkgs.jdk8
            pkgs.jdk17
            pkgs.jdk21
            pkgs.jdk25
          ];
          toolchainPaths = pkgs.lib.concatMapStringsSep "," (j: j.home) jdks;
        in
        {
          default = pkgs.mkShell {
            name = "jabel-dev";

            # jdk25 on PATH for ad-hoc java/javac; Gradle daemon runs on JAVA_HOME.
            packages = [
              pkgs.jdk25
              pkgs.git
              pkgs.ripgrep
              pkgs.fd
              pkgs.jq
            ];

            env.JAVA_HOME = pkgs.jdk21.home;

            shellHook = ''
              # Keep the Gradle user home project-local so the Foojay toolchain
              # resolver stays disabled: JDKs downloaded by Gradle would not run
              # on NixOS (dynamic linker), so only the Nix-provided ones are
              # exposed via org.gradle.java.installations.paths.
              root="$(git rev-parse --show-toplevel 2>/dev/null || pwd)"
              export GRADLE_USER_HOME="$root/.gradle-home"
              mkdir -p "$GRADLE_USER_HOME"
              printf '%s\n' \
                'org.gradle.java.installations.auto-download=false' \
                'org.gradle.java.installations.auto-detect=false' \
                'org.gradle.java.installations.paths=${toolchainPaths}' \
                > "$GRADLE_USER_HOME/gradle.properties"
              echo "jabel dev shell: JAVA_HOME=$JAVA_HOME"
            '';
          };
        }
      );
    };
}
