#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
target="${1:-all}"
if (( $# )); then shift; fi
exec bash gradlew "-PmapsyncerPaper=$target" --project-cache-dir cache/gradle-paper collectPaper -x test "$@"
