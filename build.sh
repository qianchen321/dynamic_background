#!/usr/bin/env bash
set -euo pipefail

IDE="${IDE:-C:/Program Files/JetBrains/IntelliJ IDEA 2026.3.1}"
RELEASE="${RELEASE:-21}"
ROOT="$(cd "$(dirname "$0")" && pwd)"
BUILD="${BUILD:-$ROOT/build}"

JAVAC="${JAVAC:-$IDE/jbr/bin/javac.exe}"
if [ ! -f "$JAVAC" ]; then
  JAVAC=javac
fi

rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/stage/lib" "$ROOT/dist"

cd "$ROOT"
find src -name '*.java' > "$BUILD/sources.txt"

"$JAVAC" --release "$RELEASE" -encoding UTF-8 -Xlint:-options -cp "$IDE/lib/*" \
      -d "$BUILD/classes" @"$BUILD/sources.txt"

cp -R "$ROOT/res/." "$BUILD/classes/"

jar cf "$BUILD/stage/lib/dynbg.jar" -C "$BUILD/classes" .

rm -f "$ROOT/dist/dynamic_background.zip"
(cd "$BUILD/stage" && jar cfM "$ROOT/dist/dynamic_background.zip" lib)

echo "built: $ROOT/dist/dynamic_background.zip (IDE=$IDE, release=$RELEASE)"
