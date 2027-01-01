# Plainsong

A simple, local, folder-based music player for Android 8+. Kotlin, Jetpack Compose and Media3, no WebView.
Based on the design of [simpel-musicplayer](https://github.com/zen-ith4/simpel-musicplayer) by zen-ith4.

- Albums, search, sorting, shuffle all, queue, favorites
- Synced lyrics from `.lrc` files (choose your music folder in Settings first) or from the file's own tags
- Built-in tag and cover editor (MP3, FLAC, M4A), single or batch, and an `.lrc` maker
- Multiple queues, recently played, playlist covers, built-in equalizer
- English and Persian
- Notification controls, sleep timer, speed, equalizer, pause at zero volume
- Customizable home screen widget, backup export and import
- Black and white theme, light and dark

## Get the APK
**Actions → Build APK and IPA →** latest successful run **→** `plainsong-apk`.
Updates install over each other when the repository has the `SIGNING_KEY` (base64 keystore, alias `plainsong`) and `SIGNING_PASSWORD` secrets. Without them CI signs with a temporary debug key.

Build locally (Android SDK, JDK 17, Gradle 8.14.5): `gradle -p android assembleRelease`
