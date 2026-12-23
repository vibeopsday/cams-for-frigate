#!/usr/bin/env bash
# Installs (or upgrades) the APK on a device via adb. Usage: install.sh [apk] ; device from CAMS_ADB_SERIAL if set.
# Rollback: run it again with an older APK and add --downgrade as second argument. Uninstall: install.sh --uninstall
set -euo pipefail
. "$(dirname "$0")/env.sh"
ADB="$ANDROID_HOME/platform-tools/adb"
[ -x "$ADB" ] || fail "adb missing; run scripts/fetch-artifacts.sh"
serial=(); [ -n "${CAMS_ADB_SERIAL:-}" ] && serial=(-s "$CAMS_ADB_SERIAL")
"$ADB" "${serial[@]}" get-state >/dev/null 2>&1 || fail "no adb device found (enable USB debugging and authorize this computer)"
if [ "${1:-}" = "--uninstall" ]; then "$ADB" "${serial[@]}" uninstall app.cams.client; exit 0; fi
apk="${1:-$(ls -t "$CAMS_ROOT"/dist/cams-*[0-9].apk 2>/dev/null | head -1)}"
[ -f "$apk" ] || fail "APK not found; run scripts/build.sh"
flags=(-r); [ "${2:-}" = "--downgrade" ] && flags+=(-d)
"$ADB" "${serial[@]}" install "${flags[@]}" "$apk"
