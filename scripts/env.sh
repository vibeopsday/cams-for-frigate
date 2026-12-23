# Sourced by other scripts. Resolves the project root. Android SDK, Gradle and the Gradle cache live in the shared
# dependency folder $DEPS_HOME (any folder you choose, see docs/BUILD.md); signing and build outputs stay inside the project.
CAMS_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export CAMS_ROOT
set -a
. "$CAMS_ROOT/artifacts.env"
[ -f "$CAMS_ROOT/local.env" ] && . "$CAMS_ROOT/local.env"
set +a
fail() { echo "ERROR: $*" >&2; exit 1; }
[ -n "${DEPS_HOME:-}" ] || fail "DEPS_HOME is not set: the folder for Gradle and the Android SDK (see docs/BUILD.md)"
export GRADLE_USER_HOME="$DEPS_HOME/gradle-home"
export ANDROID_USER_HOME="$CAMS_ROOT/.cache/android"
export ANDROID_HOME="$DEPS_HOME/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
GRADLE_BIN="$DEPS_HOME/gradle/gradle-$GRADLE_VERSION/bin/gradle"
