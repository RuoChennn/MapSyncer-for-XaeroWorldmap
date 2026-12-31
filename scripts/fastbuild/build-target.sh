#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
export MAPSYNCER_PYTHON="${MAPSYNCER_PYTHON:-python3}"
case "$1" in
    regression|packager) exec bash "scripts/fastbuild/build-$1.sh" ;;
    core|platform-api) exec bash gradlew -PmapsyncerTargets=libs ":libs:$1:build" ;;
    *) exec "$MAPSYNCER_PYTHON" scripts/fastbuild/build.py "$@" ;;
esac
