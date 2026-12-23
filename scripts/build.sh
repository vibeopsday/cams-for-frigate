#!/usr/bin/env bash
# Builds the APK offline into dist/. Usage: build.sh [--debug | --preview]
# --preview: release build with its own package and name ("Cams Preview"), installable next to the released app.
set -euo pipefail
. "$(dirname "$0")/env.sh"
"$CAMS_ROOT/scripts/check-env.sh" "$@"
case "${CAMS_KEYSTORE:-}" in ""|/*) ;; *) export CAMS_KEYSTORE="$CAMS_ROOT/$CAMS_KEYSTORE";; esac
mkdir -p "$CAMS_ROOT/dist"
name="$(grep '^versionName=' "$CAMS_ROOT/android/version.properties" | cut -d= -f2)"
if [ "${1:-}" = "--debug" ]; then
  "$GRADLE_BIN" -p "$CAMS_ROOT/android" --offline --no-daemon assembleDebug
  cp "$CAMS_ROOT/android/app/build/outputs/apk/debug/app-debug.apk" "$CAMS_ROOT/dist/cams-$name-DEBUG-SIGNED.apk"
elif [ "${1:-}" = "--preview" ]; then
  "$GRADLE_BIN" -p "$CAMS_ROOT/android" --offline --no-daemon assemblePreview
  cp "$CAMS_ROOT/android/app/build/outputs/apk/preview/app-preview.apk" "$CAMS_ROOT/dist/cams-$name-preview.apk"
else
  "$GRADLE_BIN" -p "$CAMS_ROOT/android" --offline --no-daemon assembleRelease
  cp "$CAMS_ROOT/android/app/build/outputs/apk/release/app-release.apk" "$CAMS_ROOT/dist/cams-$name.apk"
fi
echo "Build done: $(ls "$CAMS_ROOT/dist")"
