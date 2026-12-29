# Plainsong

A simple, local, folder-based music player for Android 8+. Kotlin, Jetpack Compose and Media3, no WebView.
Based on the design of [simpel-musicplayer](https://github.com/zen-ith4/simpel-musicplayer) by zen-ith4.

- Albums, search, sorting, shuffle all, queue, favorites
- Synced lyrics from `.lrc` files (choose your music folder in Settings first)
- Notification controls, sleep timer, speed, system equalizer, pause at zero volume
- Customizable home screen widget, backup export and import
- Black and white theme, light and dark

## Get the APK
**Actions → Android APK →** latest successful run **→** `plainsong-apk`.
CI builds use a temporary debug key, so uninstall the old version before installing a new one.

Build locally (Android SDK, JDK 17, Gradle 8.10.2): `gradle -p android assembleRelease`
