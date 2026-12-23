# External artifacts and dependencies

Only `scripts/fetch-artifacts.sh` downloads anything. Versions/checksums: `artifacts.env`, `android/gradle/libs.versions.toml`.

| Artifact | Why |
|---|---|
| Gradle 8.9 (sha256 pinned) | Build tool required by AGP 8.7; system Gradle is too old |
| Android command-line tools (sha256 pinned), platform android-35, build-tools 35.0.0, platform-tools | Compile, sign, verify, install |
| Android Gradle Plugin 8.7.3, Kotlin 2.0.21 (+ Compose compiler plugin, serialization not used as plugin) | Build Android/Kotlin/Compose |
| Compose BOM 2024.10.01 (ui, material3), activity-compose | UI |
| Media3 1.5.1 (exoplayer, hls, ui, datasource-okhttp) | HLS playback of live and recordings with authenticated client |
| OkHttp 4.12.0 | HTTP, cookies, login on 401, optional pinned self-signed certificate |
| kotlinx-serialization-json 1.7.3 | Lenient parsing of Frigate JSON |
| kotlinx-coroutines-android 1.9.0 | Async network calls |
| JUnit 4.13.2 (tests only) | Unit tests |

Maven dependencies come from Google/Maven Central into the shared `$DEPS_HOME/gradle-home`; Gradle and the Android SDK also live in `$DEPS_HOME` (downloaded archives in `$DEPS_HOME/dl`, checksums in `dl/SHA256SUMS`); the offline build uses `--offline`. Newer versions exist; they are intentionally pinned.
