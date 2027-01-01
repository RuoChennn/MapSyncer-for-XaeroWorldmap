#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
export MAPSYNCER_PYTHON="${MAPSYNCER_PYTHON:-python3}"
case "$1" in
    regression|packager) exec bash "scripts/fastbuild/build-$1.sh" ;;
    core|platform-api)
        target="$1"
        shift
        flags=()
        for flag in "$@"; do
            case "$flag" in
                --offline|-Offline) flags+=(--offline) ;;
                *) echo "Unknown flag: $flag" >&2; exit 1 ;;
            esac
        done
        exec bash gradlew -PmapsyncerTargets=libs ":libs:$target:build" "${flags[@]}"
        ;;
    *) exec "$MAPSYNCER_PYTHON" scripts/fastbuild/build.py "$@" ;;
esac
