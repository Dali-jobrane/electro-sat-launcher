# Electro-Sat Android TV Launcher

Native Android TV home screen for Electro-Sat. The launcher uses the Electro-Sat logo, lists installed apps with launcher activities, lets the user choose a TV app target, and stores favorite app shortcuts locally.

Build with `gradlew.bat assembleRelease`. The APK is written to `app/build/outputs/apk/release/`.

## Updates

Publish each APK to a GitHub Release in `Dali-jobrane/electro-sat-launcher` using the exact asset name `Electro-Sat-Launcher.apk`. From the launcher, open **Launcher Settings → System update** to download the latest release APK directly. A compact on-screen notice shows download progress. When it finishes, select **Install** to open Android's package installer. On the first update, Android may ask the user to allow installs from Electro-Sat Launcher; return to the launcher and select **Install** again.

The app drawer queries both Android TV and standard launcher activities. `QUERY_ALL_PACKAGES` is required so Android's package-visibility filtering does not hide installed launchable apps.

The application UI and package identity are Electro-Sat. This source project retains the GNU GPL v3 license notice required for the upstream Android TV launcher foundation.
