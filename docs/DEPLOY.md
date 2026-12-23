# Install on a phone

Needs a phone with Android 8.0+ (API 26) and a Frigate server reachable from it (LAN or VPN).

**Option A – adb** (from the project): enable *USB debugging* on the phone, connect it, then
```bash
scripts/install.sh            # installs the newest APK in dist/ (upgrade keeps settings)
scripts/install.sh --uninstall
```
Several devices: set `CAMS_ADB_SERIAL` in `local.env`. Rollback: `dist/` keeps only the newest version, so keep a copy of an APK elsewhere if you may need to go back; install it with `scripts/install.sh path/to/old.apk --downgrade` (only works for debuggable builds; otherwise uninstall first, which clears settings).

**Option B – sideload**: copy `cams-<version>.apk` to the phone, open it, allow "install unknown apps" for your file manager when asked.

Manual steps that cannot be automated: authorizing USB debugging / unknown-apps on the phone (Android security prompts).

Check integrity: `sha256sum -c SHA256SUMS`.

## First launch
Type the server's IP or name (e.g. `192.168.1.20` or `frigate.local`) and, if Frigate has login enabled, the username and password. The app tries the usual addresses itself (`https://…:8971`, then `http://…:5000`, then the default ports) and shows what it found, or what went wrong and what to do.
- Self-signed certificate (Frigate's port 8971 by default): the app shows its SHA-256 fingerprint and asks once. It then accepts only that certificate (shown in Settings); after replacing the certificate, use Settings > Change.
- The password is sent over plain `http` only if you typed the address with `http://` yourself.
- Language: the globe button at the top of the first screen (also in Settings): Phone language, English or Română.
- Away from home (optional, tick "Different address when away"): an `https://` address with a publicly trusted certificate (e.g. Let's Encrypt behind your reverse proxy). The app uses the home address while it answers (checked at start, on return to the app and on network changes, 2 s limit) and the away address otherwise. Settings shows which one is in use.
  The same address typed in both fields is used everywhere. Settings > Away address adds, changes or removes it later.
- With two cameras or more, "Arrange your cameras" follows: drag them between the two columns of the Live grid
  (Skip keeps the automatic layout; Settings has the same editor).
- The first time, hints on the real screens show the gestures (tap a camera, swipe between cameras, drag the
  timeline back, tap Live, swipe an alert); Settings > Show hints again shows them again.
