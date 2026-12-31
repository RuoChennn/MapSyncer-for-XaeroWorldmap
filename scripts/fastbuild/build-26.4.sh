#!/usr/bin/env bash
set -euo pipefail
exec bash "$(dirname "$0")/build-target.sh" 26.4 "$@"
