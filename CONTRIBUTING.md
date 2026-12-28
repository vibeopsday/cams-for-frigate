# Contributing

Thank you for helping. A few things keep the app small and trustworthy:

- **Bugs**: open an issue with your Frigate version (`/api/version`), the app version (Settings, bottom), the phone
  and Android version, and what you did. The problem log (Settings > Problem log) has the versions and what went wrong;
  read it before you post it. The [demo server](demo/README.md) is a quick way to reproduce a problem
  without your own cameras.
- **Translations**: copy `android/app/src/main/res/values/strings.xml` to `values-<language>/strings.xml` and
  translate the texts (keep `%1$s`, `%1$d` as they are; plurals have the forms your language needs). Add the language
  to `android/app/src/main/res/xml/locales_config.xml`. `scripts/check-rules.sh` checks Romanian is complete; other
  languages may be partial.
- **Code**: no new dependency without a reason,
  no network access other than the user's server, a bug fix comes with a test that failed before it, and every text
  the user sees is in `strings.xml`. Run `cd android && ./gradlew testDebugUnitTest lintDebug` before a pull request.
- **Features**: please open an issue first, so we can agree on it before you spend time on code. Notifications need a
  push service, which goes against the app's offline design, so they are out of scope for now.

By contributing you agree that your work is released under the [GPL-3.0](LICENSE).
