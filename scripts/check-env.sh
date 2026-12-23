#!/usr/bin/env bash
# Validates the build environment. Usage: check-env.sh [--debug]
set -euo pipefail
. "$(dirname "$0")/env.sh"
command -v java >/dev/null || fail "java (JDK 17+) not found"
[ -x "$GRADLE_BIN" ] || fail "Gradle $GRADLE_VERSION missing in $DEPS_HOME; run scripts/fetch-artifacts.sh on a connected machine"
[ -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ] || fail "Android SDK missing; run scripts/fetch-artifacts.sh"
[ -d "$ANDROID_HOME/platforms/$ANDROID_PLATFORM" ] || fail "SDK platform $ANDROID_PLATFORM missing; run scripts/fetch-artifacts.sh"
[ -d "$ANDROID_HOME/build-tools/$ANDROID_BUILD_TOOLS" ] || fail "SDK build-tools $ANDROID_BUILD_TOOLS missing; run scripts/fetch-artifacts.sh"
if [ "${1:-}" != "--debug" ]; then
  for v in CAMS_KEYSTORE CAMS_KEYSTORE_PASSWORD CAMS_KEY_ALIAS CAMS_KEY_PASSWORD; do
    [ -n "${!v:-}" ] || fail "$v is not set in local.env (see local.env.example), or use --debug"
  done
  case "$CAMS_KEYSTORE" in /*) ;; *) CAMS_KEYSTORE="$CAMS_ROOT/$CAMS_KEYSTORE";; esac
  [ -f "$CAMS_KEYSTORE" ] || fail "Keystore not found: $CAMS_KEYSTORE"
fi
echo "Environment OK."
