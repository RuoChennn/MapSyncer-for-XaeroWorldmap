#!/usr/bin/env bash
# MapSyncer build: MC 26.4 (Fabric + NeoForge, protocol 778) on Linux / WSL / macOS
# Same steps as build-26.4.bat: switch to settings-26.gradle, build both glue modules, restore settings
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

SETTINGS_FILE="$ROOT/settings.gradle"
SETTINGS_BAK="$ROOT/settings.bak.gradle"
SETTINGS_26="$ROOT/scripts/fastbuild/settings-26.gradle"
OUTPUT_DIR="$ROOT/output"

echo "============================================"
echo "  MapSyncer Build: ALL 26.4"
echo "  (Fabric + NeoForge, protocol 778)"
echo "============================================"

SWITCHED=0
if grep -q "^include 'mc-26.4:fabric'" "$SETTINGS_FILE"; then
    echo "[1/4] Settings: already using 26.x isolated"
else
    echo "[1/4] Settings: switching to settings-26.gradle..."
    cp "$SETTINGS_FILE" "$SETTINGS_BAK"
    cp "$SETTINGS_26" "$SETTINGS_FILE"
    SWITCHED=1
fi

restore_settings() {
    if [[ "$SWITCHED" -eq 1 && -f "$SETTINGS_BAK" ]]; then
        mv -f "$SETTINGS_BAK" "$SETTINGS_FILE"
    fi
}
trap restore_settings EXIT

echo "[2/4] Building mc-26.4:fabric and mc-26.4:neoforge..."
bash "$ROOT/gradlew" \
    :mc-26.4:fabric:clean :mc-26.4:fabric:build \
    :mc-26.4:neoforge:clean :mc-26.4:neoforge:build \
    -x test ${GRADLE_OFFLINE:-} --project-cache-dir cache/gradle-project-cache

echo "[3/4] Restoring settings.gradle..."
restore_settings
SWITCHED=0

echo "[4/4] Collecting JARs to output..."
mkdir -p "$OUTPUT_DIR"
for dir in mc-26.4/fabric/build/libs mc-26.4/neoforge/build/libs; do
    find "$dir" -maxdepth 1 -type f -name '*.jar' \
        ! -name '*-slim.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar' \
        -exec cp -f {} "$OUTPUT_DIR/" \;
done

echo
echo "============================================"
echo "  BUILD SUCCESSFUL"
echo "============================================"
ls -1 "$OUTPUT_DIR"/*-26.4*.jar
