#!/usr/bin/env bash
# The ONLY script that uses the network. Run it once on a connected machine.
# Puts the pinned build inputs into the shared $DEPS_HOME (only what is missing) and warms the Gradle cache.
# Android SDK licenses are accepted only if ACCEPT_ANDROID_LICENSES=yes is set by you.
set -euo pipefail
. "$(dirname "$0")/env.sh"
cd "$CAMS_ROOT"
mkdir -p "$ANDROID_USER_HOME"

fetch() { # url sha256 file
  [ -f "$3" ] && echo "$2  $3" | sha256sum -c --status - && return 0
  curl -fL --retry 3 -o "$3" "$1"
  echo "$2  $3" | sha256sum -c - || fail "checksum mismatch for $3"
  (cd "$(dirname "$3")" && sha256sum "$(basename "$3")" >> SHA256SUMS)
}

mkdir -p "$DEPS_HOME/dl"
zip="$DEPS_HOME/dl/gradle-$GRADLE_VERSION-bin.zip"
fetch "$GRADLE_URL" "$GRADLE_SHA256" "$zip"
[ -x "$GRADLE_BIN" ] || { mkdir -p "$DEPS_HOME/gradle" && unzip -q "$zip" -d "$DEPS_HOME/gradle"; }

ct="$DEPS_HOME/dl/$(basename "$CMDLINE_TOOLS_URL")"
fetch "$CMDLINE_TOOLS_URL" "$CMDLINE_TOOLS_SHA256" "$ct"

[ "${ACCEPT_ANDROID_LICENSES:-}" = "yes" ] || fail "Set ACCEPT_ANDROID_LICENSES=yes to accept the Android SDK licenses and continue."
PACKAGES=("platforms;$ANDROID_PLATFORM" "build-tools;$ANDROID_BUILD_TOOLS" "platform-tools")
if [ -x "$DEPS_HOME/setup.sh" ]; then
  # A dependency folder shared by several projects brings its own installer (it locks against parallel runs).
  CMDLINE_TOOLS_ZIP="$(basename "$ct")" "$DEPS_HOME/setup.sh" "${PACKAGES[@]}"
else
  SDKM="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
  if [ ! -x "$SDKM" ]; then
    mkdir -p "$ANDROID_HOME/cmdline-tools" && unzip -q "$ct" -d "$ANDROID_HOME/cmdline-tools"
    mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  fi
  yes | "$SDKM" --sdk_root="$ANDROID_HOME" "${PACKAGES[@]}" >/dev/null
fi

# Warm the Gradle/Maven cache so later builds can use --offline.
case "${CAMS_KEYSTORE:-}" in ""|/*) ;; *) export CAMS_KEYSTORE="$CAMS_ROOT/$CAMS_KEYSTORE";; esac  # same as build.sh
"$GRADLE_BIN" -p android --no-daemon assembleDebug assembleRelease testDebugUnitTest lintDebug
echo "Artifacts ready."
