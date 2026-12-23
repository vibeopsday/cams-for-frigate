# Build

## Quick build (any machine with the Android SDK)

Needs JDK 17+ and the Android SDK (platform 35, build-tools 35.0.0), with `ANDROID_HOME` pointing to it.

```bash
cd android
./gradlew assembleRelease      # unsigned: app/build/outputs/apk/release/app-release-unsigned.apk
./gradlew assembleDebug        # debug-signed, installable for testing
./gradlew testDebugUnitTest lintDebug
```

The wrapper downloads Gradle 8.9 and checks it against the SHA-256 in `gradle/wrapper/gradle-wrapper.properties`.
To sign a release, set `CAMS_KEYSTORE`, `CAMS_KEYSTORE_PASSWORD`, `CAMS_KEY_ALIAS` and `CAMS_KEY_PASSWORD` in the
environment (see `local.env.example`); nothing about signing is committed.

## Offline, reproducible build (the project's scripts)

The scripts pin every external input (see [ARTIFACTS.md](ARTIFACTS.md)), fetch them once, and then build with no
network. Requirements: Linux, JDK 17+ (`java`), `curl`, `unzip`, `sha256sum`, and `DEPS_HOME` set to a folder of
your choice for Gradle, the Android SDK and the Maven cache (it can be shared by several projects).

1. **Once, on a connected machine**: fetch the pinned inputs:
   ```bash
   ACCEPT_ANDROID_LICENSES=yes scripts/fetch-artifacts.sh
   ```
   Setting the variable means you accept the Android SDK licenses. Copy `$DEPS_HOME` with the project to build on an
   offline machine.
2. **Signing key**: `scripts/make-keystore.sh` creates `keystore/cams.jks` and fills `local.env`, or copy
   `local.env.example` to `local.env` and point it to your own keystore. Back it up: every future upgrade of the
   installed app needs the same key.
3. **Test**: `scripts/test.sh unit` (JVM tests + lint, no network, no device)
4. **Build**: `scripts/build.sh` → `dist/cams-<version>.apk` (`--debug` makes a debug-signed APK named
   `...-DEBUG-SIGNED.apk`; `--preview` makes `cams-<version>-preview.apk`, a release build named "Cams Preview"
   with its own package `app.cams.client.preview`, installable next to the released app for testing)
5. **Package**: `scripts/package.sh` → `dist/cams-<version>.tar.gz` with `SHA256SUMS`; older versions in `dist/` are
   removed.
6. **Checks**: `scripts/check-rules.sh`.

The version is in `android/version.properties`; `scripts/bump-version.sh patch|minor|major` raises it, once per build.

The release APK is optimized and shrunk by R8 (`isMinifyEnabled`/`isShrinkResources` in
`android/app/build.gradle.kts`). Class names in release crash traces are therefore obfuscated;
`android/app/build/outputs/mapping/release/mapping.txt` from the same build maps them back (`retrace` from the
Android SDK command-line tools).
