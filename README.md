# Electro-Sat Android TV Launcher

A home screen for Android TV boxes, in Arabic, French and English. It was written from scratch around one idea: the upper part of the screen always shows whatever has the focus, in that app's own colour, and everything else is one press away.

Build with `gradlew.bat assembleRelease`. The APK is written to `app/build/outputs/apk/release/`.

## How it is put together

- `ElectroSatActivity` owns the parts and handles the remote. **Do not rename it**: boxes remember their home app by this name.
- `Ui` holds the colours, type, focus ring and the screen unit. Sizes are in units of a 960 x 540 screen, so the layout is the same on every box.
- `Home` is the home screen, `Stage` its background. `Layers` stacks full pages (`AppsPage`, `StorePage`, `SettingsPage`, `ContactPage`) and side sheets (`Sheet`) over it.
- `AppLibrary` reads the installed apps and keeps the favourites. `QUERY_ALL_PACKAGES` is needed to list them all.
- `StoreEngine`, `LinkResolver` and `PageDownload` take an app from a link to installed. `LiveRepo` reads the dashboard's files within seconds.
- `CodePage`, opened from the store, installs an app from a code of the Downloader app. `DownloaderCode` reads the code's destination from the public information page of the AFTVnews URL Shortener; if that page changes, only this class needs work. Nothing from a code is installed before the app's name and site have been shown.
- While another launcher is the default, the home screen offers **Set as home screen**, and asks once in a side panel. `becomeHome` uses Android's own dialog on Android 10 and later and the settings before that; a TV that has neither is told so once and the button goes away.
- `Updater` looks for a new release twice a day. `UpdateNotice` announces it once over the home screen; afterwards a button stays there. It installs only when asked. What is new comes from `whats-new.json` on `main`: up to four short lines per version in `ar`, `fr` and `en`, written before the version is made official.
- `EarlyHome` is for boxes that choose their home screen before the storage is unlocked and whose own launcher is ready then (X96Q, for example): they show it after every start although Electro-Sat is the default. There the launcher runs as `EarlyHomeActivity`, which is direct boot aware, and the first activity is turned off. It is not used elsewhere, because Android forgets a direct boot aware default when another launcher is not. Until the storage is unlocked nothing saved may be read: only the logo is shown (`waiting`), then the activity is recreated.
- `BootReceiver` is the second way in: it opens the launcher after a start when it is the default home and is not showing. On Android 10 and later this may need the "display over other apps" permission; it is asked for only after a start at which the launcher did not come up.
- `StoreEngine.updates()` counts the store apps with a newer version on the dashboard; the number is on the store's button and those apps come first in the store.
- `StoragePage`, opened from the settings, shows the free space (`Storage`) and the apps that did not come with the system. Android asks before it removes one. Sizes are of the app's own files, without its data.
- All words are in `res/values`, `res/values-ar` and `res/values-fr`. Add each new one to all three.
- `ContactPage` shows the contacts from `contact.json`, each with a QR code that `QrCode` draws. `LiveFile` follows that file and `announcements.json`.

1.0.0 (code 32) is the first public version. The test versions before it had higher names, up to 2.0.1, so a box that still has one must be updated by hand; the version code keeps rising so that 1.0.0 installs over them.

Publish each APK as a GitHub Release named `v` plus its version, with the asset `Electro-Sat-Launcher.apk`.

## Dashboard

https://electro-sat-panel.pages.dev is the dashboard. `docs/` is its page (GitHub Pages, `gh-pages` branch); the free Cloudflare Pages project `electro-sat-panel` holds only `server/panel.js`, uploaded as `_worker.js`, which passes that page on, so a new page needs no upload there. The old GitHub address sends people to the new one. `server/worker.js` is its server: the Cloudflare Worker `electro-sat-dashboard` with the D1 database of the same name, bound as `DB`. Both are on free plans.

- The page never talks to GitHub. The Worker makes every change itself, through a private GitHub App that is installed on this repository only (**Contents: read and write**). The App's key never expires, so there is no token to renew. The owner makes the link once with **ربط دائم** in **المستخدمون**.
- People sign in with a user name and password. The browser sends a PBKDF2 hash of the password and the Worker stores a salted hash of that. Six wrong tries stop that address for 15 minutes.
- The owner adds users in **المستخدمون** and chooses what each may change: the bar (`ads`), the store (`apps`) or the versions (`versions`). The Worker checks this on every request, so changing, disabling or deleting a user takes effect at once. Only the owner can manage users.
- The owner can hand the dashboard to another user (**نقل ملكية اللوحة**) and stay as an ordinary user or leave. There is always exactly one owner.
- A browser stays signed in until someone signs out there, the account is changed or stopped, or it is not used for 60 days.
- The page is in Arabic, French and English and starts in the device's language. Arabic is written in `docs/dashboard.js` and `docs/index.html`; `docs/lang.js` maps each Arabic text to the other two.
- After changing `style.css`, `lang.js`, `icons.js` or `dashboard.js`, raise the `?v=` numbers in `docs/index.html`, or browsers mix old and new files for ten minutes.
- If the owner forgets the password, **نسيت كلمة السر؟** asks for a short-lived fine-grained token from the `Dali-jobrane` account as proof. Whoever controls that account can always recover the dashboard.
- After changing `server/worker.js`, deploy it to the Worker again; `update-github.bat` does not do that.

One **نشر** button publishes everything that changed, **السجل** brings back an earlier publication, and an APK of up to 30 MB can be uploaded into `apps/`.

## Public address

https://electro-sat.pages.dev is the public site and `/app` on it is the newest official APK. It is the free Cloudflare Pages project `electro-sat`, which holds only `server/site.js`, uploaded as `_worker.js`; `update-github.bat` does not do that. The page itself is in the repository `Dali-jobrane/electro-sat`.

## announcements.json

While it is on screen, the launcher asks GitHub every 10 seconds for the newest commit and reads this file from it (every minute before 1.2.2, with up to five minutes of server caching), and keeps the last copy when offline. `active` shows or hides the bar, `style` sets `size` (`small`, `medium`, `large`) and `speed` (`slow`, `normal`, `fast`), and `items` holds up to 10 messages with `enabled`, `label`, `message` and `color` (`gold`, `red`, `green`, `blue`). The messages run as an endless news-style ticker until `active` is `false`.

The top-level `enabled`, `label` and `message` are for early test versions. The launcher ignores them when `items` is present.

## contact.json

The owner edits it in **التواصل**; the Worker refuses it to everyone else. `links` holds up to 12 contacts in the order shown, each with `type` (`whatsapp`, `phone`, `facebook`, `instagram`, `tiktok`, `youtube`, `telegram`, `website`, `email`), `value`, an optional `label` and `enabled`. Launcher 1.0.1 and later shows the enabled ones, within seconds, and hides **Contact us** when there are none. Launcher 1.0.0 always shows the first WhatsApp number.

## App store

**App store** on the home screen lists the apps in `catalog.json`, which the dashboard edits. New apps appear without a launcher update. Each app needs a `name` and an HTTPS `apkUrl`, which may be the file, a redirect or a page that starts the download (launcher 1.2.1 and later); `version`, `description` and `iconUrl` are optional. The launcher reads the package name from the downloaded APK, shows **Update** when `version` is newer than the installed one, and Android asks for confirmation before each install. The dashboard finds the name, `version`, `description` and `iconUrl` by itself: `docs/icons.js` reads them out of the APK behind the link (the description, and the icon if need be, from its page) through the Worker's `/peek`. It reads the version again each time the store is opened, and **نشر** stores the icon as `apps/icon-….png`. A picture chosen by hand is stored as `apps/picture-….png` and is never replaced automatically.

## Releases

On the owner's computer, double-click `update-github.bat`. It builds the APK with the local signing key, pushes the code to `main`, publishes `docs/` to the `gh-pages` branch, and puts the APK in the `apk-build` branch, ready to be attached to a release. It never overwrites `announcements.json`, `catalog.json` or `contact.json`, because the dashboard owns them. Raise `versionName` and `versionCode` for each release, publish it as a pre-release, test it on one TV, then press **اجعلها النسخة الرسمية** on the dashboard's versions page (or clear "Set as a pre-release") to offer it to everyone.
