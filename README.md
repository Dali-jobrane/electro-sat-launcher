# Electro-Sat Android TV Launcher

A home screen for Android TV boxes, in Arabic, French and English. Version 2 was written from scratch around one idea: the upper part of the screen always shows whatever has the focus, in that app's own colour, and everything else is one press away.

Build with `gradlew.bat assembleRelease`. The APK is written to `app/build/outputs/apk/release/`.

## How it is put together

- `ElectroSatActivity` owns the parts and handles the remote. **Do not rename it**: boxes remember their home app by this name.
- `Ui` holds the colours, type, focus ring and the screen unit. Sizes are in units of a 960 x 540 screen, so the layout is the same on every box.
- `Home` is the home screen, `Stage` its background. `Layers` stacks full pages (`AppsPage`, `StorePage`, `SettingsPage`, `ContactPage`) and side sheets (`Sheet`) over it.
- `AppLibrary` reads the installed apps and keeps the favourites. `QUERY_ALL_PACKAGES` is needed to list them all.
- `StoreEngine`, `LinkResolver` and `PageDownload` take an app from a link to installed. `LiveRepo` reads the dashboard's files within seconds.
- `Updater` looks for a new release twice a day and shows it on the home screen. It installs only when asked.
- All words are in `res/values`, `res/values-ar` and `res/values-fr`. Add each new one to all three.
- The WhatsApp number is in `ContactPage` and in the code `drawable-nodpi/contact_qr.png`; change both together.

Publish each APK as a GitHub Release named `v` plus its version, with the asset `Electro-Sat-Launcher.apk`.

## Dashboard

Four sections: the announcement bar, the store's apps, the launcher's versions and the account. One **نشر** button publishes everything that changed; **السجل** brings back an earlier publication. An APK can be uploaded from the page into `apps/` (up to 30 MB).

`docs/` is a static dashboard for GitHub Pages (Settings → Pages → Deploy from a branch → `gh-pages` / root). It is free and has no server. Anyone can open the page, but it can only save with a GitHub token that has write access to this repository.

- Sign in with a user name and password from any device. `login.json` holds the owner's GitHub token, encrypted in the browser with them (PBKDF2 + AES-GCM). That file is public, so the password must be long: the dashboard requires at least 16 characters.
- The token is **fine-grained**, limited to this repository with **Contents: read and write**. It is pasted once when the dashboard is linked, and again only when it expires. Never commit a plain token.
- Changing the password does not lock out someone who knows the old one, because earlier versions of `login.json` stay in the history. If a password leaks, delete the token in GitHub → Settings → Developer settings and link the dashboard again.

## announcements.json

While it is on screen, the launcher asks GitHub every 10 seconds for the newest commit and reads this file from it (every minute before 1.2.2, with up to five minutes of server caching), and keeps the last copy when offline. `active` shows or hides the bar, `style` sets `size` (`small`, `medium`, `large`) and `speed` (`slow`, `normal`, `fast`), and `items` holds up to 10 messages with `enabled`, `label`, `message` and `color` (`gold`, `red`, `green`, `blue`). The messages run as an endless news-style ticker until `active` is `false`.

The top-level `enabled`, `label` and `message` are for launcher 1.1.0 and earlier. Version 1.2.0 ignores them when `items` is present.

## App store

**App store** on the home screen lists the apps in `catalog.json`, which the dashboard edits. New apps appear without a launcher update. Each app needs a `name` and an HTTPS `apkUrl`, which may be the file, a redirect or a page that starts the download (launcher 1.2.1 and later); `version`, `description` and `iconUrl` are optional. The launcher reads the package name from the downloaded APK, shows **Update** when `version` is newer than the installed one, and Android asks for confirmation before each install.

## Releases

On the owner's computer, double-click `update-github.bat`. It builds the APK with the local signing key, pushes the code to `main`, publishes `docs/` to the `gh-pages` branch, and puts the APK in the `apk-build` branch, ready to be attached to a release. It never overwrites `announcements.json` or `catalog.json`, because the dashboard owns them. Raise `versionName` and `versionCode` for each release, publish it as a pre-release, test it on one TV, then press **اجعلها النسخة الرسمية** on the dashboard's versions page (or clear "Set as a pre-release") to offer it to everyone.
