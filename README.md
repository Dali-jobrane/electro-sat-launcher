# Electro-Sat Android TV Launcher

Native Android TV home screen for Electro-Sat. The launcher uses the Electro-Sat logo, lists installed apps with launcher activities, lets the user choose a TV app target, and stores favorite app shortcuts locally.

Build with `gradlew.bat assembleRelease`. The APK is written to `app/build/outputs/apk/release/`.

## Updates

Publish each APK to a GitHub Release in `Dali-jobrane/electro-sat-launcher` using the exact asset name `Electro-Sat-Launcher.apk`. From the launcher, open **Launcher Settings → System update** to check the installed version against the latest GitHub release. When it is current, a compact on-screen notice shows the version and says the app is up to date, then disappears after five seconds. When a newer version exists, the notice shows download progress and then an **Install** button. On the first update, Android may ask the user to allow installs from Electro-Sat Launcher; return to the launcher and select **Install** again. **Launcher Settings → Contact seller** opens a read-only WhatsApp contact page for +216 21 073 516. Launcher settings include **Set to default**, which opens Android's home app selection.

The app drawer queries both Android TV and standard launcher activities. `QUERY_ALL_PACKAGES` is required so Android's package-visibility filtering does not hide installed launchable apps.

The application UI and package identity are Electro-Sat. This source project retains the GNU GPL v3 license notice required for the upstream Android TV launcher foundation.
## Announcements dashboard

`docs/` is a static dashboard for GitHub Pages (Settings → Pages → Deploy from a branch → `gh-pages` / root). It is free and has no server. Anyone can open the page, but it can only save with a GitHub token that has write access to this repository.

- Sign in with a user name and password from any device. `login.json` holds the owner's GitHub token, encrypted in the browser with them (PBKDF2 + AES-GCM). That file is public, so the password must be long: the dashboard requires at least 16 characters.
- The token is **fine-grained**, limited to this repository with **Contents: read and write**. It is pasted once when the dashboard is linked, and again only when it expires. Never commit a plain token.
- Changing the password does not lock out someone who knows the old one, because earlier versions of `login.json` stay in the history. If a password leaks, delete the token in GitHub → Settings → Developer settings and link the dashboard again.

## announcements.json

While it is on screen, the launcher asks GitHub every 10 seconds for the newest commit and reads this file from it (every minute before 1.2.2, with up to five minutes of server caching), and keeps the last copy when offline. `active` shows or hides the bar, `style` sets `size` (`small`, `medium`, `large`) and `speed` (`slow`, `normal`, `fast`), and `items` holds up to 10 messages with `enabled`, `label`, `message` and `color` (`gold`, `red`, `green`, `blue`). The messages run as an endless news-style ticker until `active` is `false`.

The top-level `enabled`, `label` and `message` are for launcher 1.1.0 and earlier. Version 1.2.0 ignores them when `items` is present.

## App store

**Launcher Settings → App store** lists the apps in `catalog.json`, which the dashboard edits. New apps appear without a launcher update. Each app needs a `name` and an HTTPS `apkUrl`, which may be the file, a redirect or a page that starts the download (launcher 1.2.1 and later); `version`, `description` and `iconUrl` are optional. The launcher reads the package name from the downloaded APK, shows **Update** when `version` is newer than the installed one, and Android asks for confirmation before each install.

## Releases

On the owner's computer, double-click `update-github.bat`. It builds the APK with the local signing key, pushes the code to `main`, publishes `docs/` to the `gh-pages` branch, and puts the APK in the `apk-build` branch, ready to be attached to a release. It never overwrites `announcements.json` or `catalog.json`, because the dashboard owns them. Raise `versionName` and `versionCode` for each release, publish it as a pre-release, test it on one TV, then clear "Set as a pre-release" to offer it through **System update**.
