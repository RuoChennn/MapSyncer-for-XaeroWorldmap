#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
"${MAPSYNCER_PYTHON:-python3}" scripts/testing/run-regressions.py
