#!/usr/bin/env bash
# Verifies release artifacts, deploys to Maven, attaches assets, and publishes the GitHub Release.
set -euo pipefail

REPO_URL="https://repo.morphismmc.net/releases"
MAVEN_USER="ci-deploy"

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
### Artifacts & Quick Setup

| Artifact | SHA-256 |
| :--- | :--- |
EOF
  while read -r sha file; do
    echo "| \`${file}\` | \`${sha}\` |"
  done < release-assets/SHA256SUMS.txt
  cat <<EOF

\`\`\`kotlin
repositories {
    maven("https://repo.morphismmc.net/releases")
}

dependencies {
    annotationProcessor("net.morphismmc:jabel:${version}")
}
\`\`\`

\`\`\`xml
<repositories>
    <repository>
        <id>morphismmc</id>
        <url>https://repo.morphismmc.net/releases</url>
    </repository>
</repositories>

<annotationProcessorPaths>
    <path>
        <groupId>net.morphismmc</groupId>
        <artifactId>jabel</artifactId>
        <version>${version}</version>
    </path>
</annotationProcessorPaths>
\`\`\`
<!-- jabel-artifacts-end -->
EOF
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

if [ -z "${CI_DEPLOY_TOKEN:-}" ]; then
  echo "::error::Missing CI_DEPLOY_TOKEN secret" >&2
  return 1 2>/dev/null || exit 1
fi

pom_url="${REPO_URL}/net/morphismmc/jabel/${version}/jabel-${version}.pom"
code=$(curl -sS -o /dev/null -w '%{http_code}' -u "${MAVEN_USER}:${CI_DEPLOY_TOKEN}" "$pom_url")
if [ "$code" = "200" ]; then
  echo "POM already exists at ${pom_url} — skipping deploy."
elif [ "$code" = "404" ]; then
  ./gradlew --no-daemon -Pjabel.version="$version" publish
  for i in 1 2 3 4 5 6; do
    code=$(curl -sS -o /dev/null -w '%{http_code}' -u "${MAVEN_USER}:${CI_DEPLOY_TOKEN}" "$pom_url" || true)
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
    echo "- **Maven**: \`net.morphismmc:jabel:${version}\` ([MorphismMC Releases](${REPO_URL}))"
    echo "- **GitHub Release**: [${tag}](https://github.com/${GITHUB_REPOSITORY}/releases/tag/${tag})"
    echo ""
    cat release-notes/RELEASE_NOTES.md
  } >> "$GITHUB_STEP_SUMMARY"
fi
