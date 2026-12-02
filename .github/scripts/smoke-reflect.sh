#!/usr/bin/env bash
# Smoke-tests Jabel's flagless javac path (shaded Reflect module-open fallback).
set -euo pipefail

PLUGIN_JAR="${1:-}"
if [ -n "$PLUGIN_JAR" ]; then
  if [ ! -f "$PLUGIN_JAR" ]; then
    echo "::error::Plugin JAR not found: ${PLUGIN_JAR}" >&2
    exit 1
  fi
else
  mapfile -t JARS < <(
    find build/libs -maxdepth 1 -type f -name 'jabel-*.jar' \
      ! -name '*-unshaded.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar'
  )
  if [ "${#JARS[@]}" -ne 1 ]; then
    echo "::error::Expected 1 shaded plugin JAR in build/libs, found ${#JARS[@]}" >&2
    exit 1
  fi
  PLUGIN_JAR="${JARS[0]}"
fi

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

cat <<'EOF' > "$WORK/SmokeTest.java"
public sealed interface SmokeTest permits SmokeTest.Box {
  record Box(int value) implements SmokeTest {}
  static int eval(SmokeTest s) {
    return switch (s) {
      case Box(byte b) -> b + 1;
      case Box(int i) -> i;
    };
  }
  public static void main(String[] args) {
    if (eval(new Box(41)) != 42 || eval(new Box(1000)) != 1000) {
      throw new AssertionError("Unexpected evaluation result");
    }
  }
}
EOF

mkdir -p "$WORK/out"
env -u JDK_JAVA_OPTIONS -u JAVA_TOOL_OPTIONS \
  javac --release 8 -processorpath "$PLUGIN_JAR" -d "$WORK/out" "$WORK/SmokeTest.java"

shopt -s nullglob
CLASSES=("$WORK"/out/*.class)
[ "${#CLASSES[@]}" -ge 2 ] || { echo "::error::Expected >=2 classes, got ${#CLASSES[@]}" >&2; exit 1; }

for cf in "${CLASSES[@]}"; do
  OUT=$(javap -v "$cf")
  grep -q "major version: 52" <<< "$OUT" || { echo "::error::$cf is not v52" >&2; exit 1; }
  ! grep -q "java/lang/Record" <<< "$OUT" || { echo "::error::$cf kept java/lang/Record" >&2; exit 1; }
done

env -u JDK_JAVA_OPTIONS -u JAVA_TOOL_OPTIONS java -cp "$WORK/out" SmokeTest
echo "Flagless Reflect smoke test passed (${#CLASSES[@]} v52 classes verified via ${PLUGIN_JAR})."
