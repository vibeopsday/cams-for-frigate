# Cams for Frigate

A fast, private Android app for your own [Frigate](https://frigate.video) NVR. Live view, recordings and alerts,
talking only to your server: no cloud, no account, no tracking, no Google services.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1-live.jpg" width="24%" alt="Live view of five cameras, one with a person alert">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3-recording.jpg" width="24%" alt="Camera page playing a recording, timeline with alerts">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4-events.jpg" width="24%" alt="Alerts grouped by day, the ones not opened yet marked New">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8-hint.jpg" width="24%" alt="First-start hint: the screen is dimmed around a camera tile and a hand shows the tap">
</p>

> Not affiliated with the Frigate project. The screenshots come from the [demo server](demo/README.md) with
> public-domain clips.

## Features

- **Live grid** of all cameras, laid out by their shape; a camera with an alert going on is highlighted.
- **Camera pages**: swipe left or right to change camera, round and round. With the phone upright the picture is at the
  top and the controls under it; one tap goes full screen.
- **One timeline for live and recordings**: drag it back to watch what was recorded, tap Live to return; alerts are
  marked on it.
- **Alerts by day**, with per-camera filters and a calendar to jump to a date; swipe one to the right to play its clip
  in place.
- **"New" on the alerts you have not opened**, kept in Frigate for your user, so it is the same on all your devices.
- **Hints on the real screens**: the first time, the element to use is highlighted and a hand shows the gesture.
- **Guided first start**: type only the IP or name. The app finds the address and port, says in plain words what is
  wrong if something is (nothing answers, wrong password, a proxy instead of Frigate…), and asks once before
  trusting a self-signed certificate. After that it accepts only that certificate.
- **Arrange your cameras** in the two columns of the Live grid, right after setup or later in Settings.
- **Away from home**: one address by default; tick "Different address when away" for a second one, which the app
  uses by itself when the home one does not answer.
- **English and Romanian**, chosen inside the app.
- Small (under 3 MB), Android 8.0 or newer. No notifications.

## Privacy

The app connects only to the addresses you type. It sends nothing anywhere else: no analytics, ads, crash
reporters or update checks. A small problem log is kept on the phone for bug reports; it leaves the phone only if you
share or save it, and addresses, user, passwords and camera names are taken out of it. Your password and the login session are stored encrypted on the phone. Over plain `http` the password is sent
only if you typed the `http://` address yourself.

## Install

1. Download the APK from [Releases](../../releases), or add this repository to
   [Obtainium](https://github.com/ImranR98/Obtainium) to get updates.
2. Check it if you like:
   - `sha256sum -c SHA256SUMS` next to the APK;
   - the signing certificate, `apksigner verify --print-certs` shows its SHA-256 digest as
     `b8159aa872bd777a230fec29170b09269902a22ab4c3ceb6bd556636767df999`.
3. Open it, type your Frigate server's IP or name, and your username and password if Frigate has login enabled.

Tested with Frigate 0.18. More in [docs/DEPLOY.md](docs/DEPLOY.md).

## Build from source

```sh
cd android
./gradlew assembleRelease     # unsigned APK in app/build/outputs/apk/release/
./gradlew testDebugUnitTest   # unit tests, no device needed
```

Needs JDK 17 and the Android SDK (`ANDROID_HOME`). Signed release builds, offline builds and the project's checks:
[docs/BUILD.md](docs/BUILD.md).

## Try it without cameras

[demo/](demo/README.md) starts a real Frigate server in Docker with five looping clips as cameras, for trying the
app, reproducing a bug or taking screenshots.

## Contributing

Bug reports with the problem log (Settings > Problem log) help most. Translations are welcome: one file,
`android/app/src/main/res/values-<language>/strings.xml`. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Support

The app is free and stays free. If it is useful to you, you can buy me a coffee on
[Ko-fi](https://ko-fi.com/vibeopsday). Thank you!

## License

[GPL-3.0](LICENSE). Frigate is a trademark of its owners; this app only uses its public API.
