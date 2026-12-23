# Electro-Sat Android TV Launcher

Native Android TV home screen for Electro-Sat. The launcher uses the Electro-Sat logo, detects installed launchable apps, lets the user choose a TV APP target, and stores favorite app shortcuts locally.

Build with `gradlew.bat assembleRelease`. The APK is written to `app/build/outputs/apk/release/`.

## Updates

Publish each APK to a GitHub Release in `Dali-jobrane/electro-sat-launcher` using the exact asset name `Electro-Sat-Launcher.apk`. From the launcher, open **Launcher Settings → System update** to download the latest release APK directly. The APK is downloaded to the device's Downloads folder; Android may ask the user to confirm installation.

The application UI and package identity are Electro-Sat. This source project retains the GNU GPL v3 license notice required for the upstream Android TV launcher foundation.
