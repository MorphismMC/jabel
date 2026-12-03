#!/usr/bin/env bash
# Verifies release artifacts, deploys to MorphismMC Maven & Maven Central, attaches assets, and publishes the GitHub Release.
set -euo pipefail

CENTRAL_REPO_URL="https://repo1.maven.org/maven2"

if [ -z "${ORG_GRADLE_PROJECT_signingInMemoryKeyId:-}" ]; then
  unset ORG_GRADLE_PROJECT_signingInMemoryKeyId
fi
if [ -z "${ORG_GRADLE_PROJECT_signingInMemoryKeyPassword:-}" ]; then
  unset ORG_GRADLE_PROJECT_signingInMemoryKeyPassword
fi

read_prop_version() {
  sed -n 's/^jabel\.version=//p' gradle.properties | tr -d '[:space:]'
}

version="${VERSION:-}"
version="${version#v}"
version="${version//[[:space:]]/}"
dry_run="${DRY_RUN:-false}"

if [ -z "$version" ] && [ "$dry_run" = "true" ]; then
  version=$(read_prop_version)
  version="${version%-SNAPSHOT}"
fi

if [ -z "$version" ] || [[ "$version" == *-SNAPSHOT ]] || ! [[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$ ]]; then
  echo "::error::Invalid release version: '${version}'" >&2
  exit 1
fi

tag="${TAG:-v${version}}"
prerelease="false"
[[ "$version" == *-* ]] && prerelease="true"

if [ -z "${RELEASE_SHA:-}" ] && [ "$dry_run" != "true" ]; then
  if git rev-parse -q --verify "refs/tags/${tag}" >/dev/null; then
    git checkout --detach "refs/tags/${tag}"
    echo "Tag ${tag} exists — building $(git rev-parse HEAD)."
  else
    target_sha=$(gh release view "$tag" --json targetCommitish --jq '.targetCommitish // empty' 2>/dev/null || true)
    if [ -n "$target_sha" ] && git cat-file -e "${target_sha}^{commit}" 2>/dev/null; then
      git checkout --detach "$target_sha"
      echo "Release ${tag} targets ${target_sha} — building $(git rev-parse HEAD)."
    fi
  fi
fi

./gradlew --no-daemon -Pjabel.version="$version" check assemble
bash .github/scripts/smoke-reflect.sh "build/libs/jabel-${version}.jar"

rm -rf release-assets release-notes
mkdir -p release-assets release-notes
cp \
  "build/libs/jabel-${version}.jar" \
  "build/libs/jabel-${version}-sources.jar" \
  "build/libs/jabel-${version}-javadoc.jar" \
  release-assets/
(cd release-assets && sha256sum *.jar > SHA256SUMS.txt)

{
  cat <<'EOF'
<!-- jabel-artifacts-start -->
### Artifacts

| Artifact | SHA-256 |
| :--- | :--- |
EOF
  while read -r sha file; do
    echo "| \`${file}\` | \`${sha}\` |"
  done < release-assets/SHA256SUMS.txt
  echo "<!-- jabel-artifacts-end -->"
} > release-notes/artifacts.md

if [ "$dry_run" = "true" ]; then
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    {
      echo "## Dry-Run Verification Summary (${tag})"
      echo ""
      cat release-notes/artifacts.md
    } >> "$GITHUB_STEP_SUMMARY"
  fi
  echo "Dry run complete for ${tag}."
  exit 0
fi

repo_url="${MORPHISMMC_MAVEN_URL:-}"
repo_url="${repo_url%/}"
if [ -z "$repo_url" ] || [ -z "${MORPHISMMC_MAVEN_NAME:-}" ] || [ -z "${MORPHISMMC_MAVEN_TOKEN:-}" ]; then
  echo "::error::Missing MORPHISMMC_MAVEN_URL, MORPHISMMC_MAVEN_NAME, or MORPHISMMC_MAVEN_TOKEN" >&2
  exit 1
fi

pom_url="${repo_url}/net/morphismmc/jabel/${version}/jabel-${version}.pom"
code=$(curl -sS -o /dev/null -w '%{http_code}' -u "${MORPHISMMC_MAVEN_NAME}:${MORPHISMMC_MAVEN_TOKEN}" "$pom_url")
if [ "$code" = "200" ]; then
  echo "POM already exists at ${pom_url} — skipping MorphismMC Maven deploy."
elif [ "$code" = "404" ]; then
  ./gradlew --no-daemon -Pjabel.version="$version" publishAllPublicationsToMorphismMCRepository
  for i in 1 2 3 4 5 6; do
    code=$(curl -sS -o /dev/null -w '%{http_code}' -u "${MORPHISMMC_MAVEN_NAME}:${MORPHISMMC_MAVEN_TOKEN}" "$pom_url" || true)
    [ "$code" = "200" ] && break
    if [ "$i" = "6" ]; then
      echo "::error::POM unreachable after publish (HTTP ${code}): ${pom_url}" >&2
      exit 1
    fi
    sleep 5
  done
else
  echo "::error::Unexpected HTTP ${code} probing ${pom_url}" >&2
  exit 1
fi

central_pom_url="${CENTRAL_REPO_URL}/net/morphismmc/jabel/${version}/jabel-${version}.pom"
central_code=$(curl -sS -o /dev/null -w '%{http_code}' "$central_pom_url")
if [ "$central_code" = "200" ]; then
  echo "POM already exists at ${central_pom_url} — skipping Maven Central deploy."
elif [ "$central_code" = "404" ]; then
  if [ -z "${ORG_GRADLE_PROJECT_mavenCentralUsername:-}" ] || [ -z "${ORG_GRADLE_PROJECT_mavenCentralPassword:-}" ]; then
    echo "::error::Missing MAVEN_CENTRAL_USERNAME or MAVEN_CENTRAL_PASSWORD secret" >&2
    exit 1
  fi
  if [ -z "${ORG_GRADLE_PROJECT_signingInMemoryKey:-}" ]; then
    echo "::error::Missing SIGNING_IN_MEMORY_KEY secret (required for Maven Central)" >&2
    exit 1
  fi
  ./gradlew --no-daemon -Pjabel.version="$version" publishAndReleaseToMavenCentral
else
  echo "::error::Unexpected HTTP ${central_code} probing ${central_pom_url}" >&2
  exit 1
fi

if gh release view "$tag" --json body --jq '.body' > release-notes/existing-body.md 2>/dev/null; then
  python3 - <<'PY'
import pathlib, re

existing = pathlib.Path("release-notes/existing-body.md").read_text(encoding="utf-8")
artifacts = pathlib.Path("release-notes/artifacts.md").read_text(encoding="utf-8").strip()
cleaned = re.sub(
    r"\s*<!-- jabel-artifacts-start -->.*?<!-- jabel-artifacts-end -->\s*",
    "\n",
    existing,
    flags=re.S,
).strip()
merged = f"{cleaned}\n\n{artifacts}\n" if cleaned else f"{artifacts}\n"
pathlib.Path("release-notes/RELEASE_NOTES.md").write_bytes(merged.encode("utf-8"))
PY
  gh release upload "$tag" release-assets/*.jar release-assets/SHA256SUMS.txt --clobber
  prerelease_flag="--prerelease=false"
  [ "$prerelease" = "true" ] && prerelease_flag="--prerelease"
  gh release edit "$tag" --notes-file release-notes/RELEASE_NOTES.md --draft=false "$prerelease_flag"
else
  cp release-notes/artifacts.md release-notes/RELEASE_NOTES.md
  create_args=("$tag" release-assets/*.jar release-assets/SHA256SUMS.txt --title "$tag" --notes-file release-notes/RELEASE_NOTES.md)
  [ "$prerelease" = "true" ] && create_args+=(--prerelease)
  gh release create "${create_args[@]}"
fi

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "## Release Published: ${tag}"
    echo ""
    echo "- **Maven Central**: \`net.morphismmc:jabel:${version}\` ([Central Portal](https://central.sonatype.com/artifact/net.morphismmc/jabel/${version}))"
    echo "- **MorphismMC Maven**: \`net.morphismmc:jabel:${version}\` ([MorphismMC Releases](${repo_url}))"
    echo "- **GitHub Release**: [${tag}](https://github.com/${GITHUB_REPOSITORY}/releases/tag/${tag})"
    echo ""
    cat release-notes/RELEASE_NOTES.md
  } >> "$GITHUB_STEP_SUMMARY"
fi
