# Electro-Sat Android TV Launcher

Native Android TV home screen for Electro-Sat. The launcher uses the Electro-Sat logo, lists installed apps with launcher activities, lets the user choose a TV app target, and stores favorite app shortcuts locally.

Build with `gradlew.bat assembleRelease`. The APK is written to `app/build/outputs/apk/release/`.

## Updates

Publish each APK to a GitHub Release in `Dali-jobrane/electro-sat-launcher` using the exact asset name `Electro-Sat-Launcher.apk`. From the launcher, open **Launcher Settings → System update** to check the installed version against the latest GitHub release. When it is current, a compact on-screen notice shows the version and says the app is up to date, then disappears after five seconds. When a newer version exists, the notice shows download progress and then an **Install** button. On the first update, Android may ask the user to allow installs from Electro-Sat Launcher; return to the launcher and select **Install** again. **Launcher Settings → Contact seller** opens a read-only WhatsApp contact page for +216 21 073 516. Launcher settings include **Set to default**, which opens Android's home app selection.

The app drawer queries both Android TV and standard launcher activities. `QUERY_ALL_PACKAGES` is required so Android's package-visibility filtering does not hide installed launchable apps.

The application UI and package identity are Electro-Sat. This source project retains the GNU GPL v3 license notice required for the upstream Android TV launcher foundation.
# Live announcements

Edit `announcements.json` in the repository to change the bottom announcement bar. Set `enabled` to `true` to show it and `false` to hide it. `label` and `message` control the text. The launcher refreshes the file every minute while it is open. The GitHub file editor requires an account with write access to this repository.

