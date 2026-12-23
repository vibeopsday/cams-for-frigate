#!/usr/bin/env bash
# Builds a release APK and assembles dist/cams-<version>/ (APK, checksums, install notes).
set -euo pipefail
. "$(dirname "$0")/env.sh"
cd "$CAMS_ROOT"
scripts/test.sh unit
scripts/build.sh
name="$(grep '^versionName=' android/version.properties | cut -d= -f2)"
out="dist/cams-$name"
rm -rf "$out" && mkdir -p "$out"
cp "dist/cams-$name.apk" "$out/"
cp docs/DEPLOY.md "$out/INSTALL.md"
"$ANDROID_HOME/build-tools/$ANDROID_BUILD_TOOLS/apksigner" verify "$out/cams-$name.apk" >/dev/null
perms="$("$ANDROID_HOME/build-tools/$ANDROID_BUILD_TOOLS/aapt2" dump permissions "$out/cams-$name.apk" | grep "^uses-permission" | grep -v DYNAMIC_RECEIVER | sed "s/.*name='\(.*\)'.*/\1/" | sort | tr '\n' ' ')"
[ "$perms" = "android.permission.ACCESS_NETWORK_STATE android.permission.INTERNET " ] || fail "unexpected permissions: $perms"
(cd "$out" && sha256sum "cams-$name.apk" > SHA256SUMS)
tar -C dist -czf "dist/cams-$name.tar.gz" "cams-$name"
echo "Package ready: dist/cams-$name.tar.gz"
# Keep only the newest version in dist/: everything else produced by earlier builds is removed.
find "$CAMS_ROOT/dist" -mindepth 1 -maxdepth 1 -name 'cams-*' ! -name "cams-$name" ! -name "cams-$name.*" ! -name "cams-$name-*" -exec rm -rf -- {} +
echo "dist/ now holds only version $name"
