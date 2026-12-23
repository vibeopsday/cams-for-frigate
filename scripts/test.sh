#!/usr/bin/env bash
# unit: JVM tests, no device/network. device: instrumented tests are not defined (nothing to run yet).
set -euo pipefail
. "$(dirname "$0")/env.sh"
case "${1:-unit}" in
  unit) "$GRADLE_BIN" -p "$CAMS_ROOT/android" --offline --no-daemon testDebugUnitTest lintDebug ;;
  *) fail "usage: test.sh unit" ;;
esac
