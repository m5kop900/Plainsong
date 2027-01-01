# Agent guide

Plainsong is a local music player for Android, being ported to iOS on branch `ios` (see `ios-plan.md`). Shared code is in `shared/`, the iOS shell in `iosApp/`. The desktop (Electron/Tauri/web) code was removed; do not bring it back.

## Layout
All Kotlin is in `android/app/src/main/java/com/simple/player/` (package `com.simple.player`, applicationId `com.plainsong.player`).
- `MainActivity.kt`: activity and player connection. `App.kt`: main screens. `Components.kt`, `Theme.kt`
- `TrackList.kt`: MediaStore loading and cache (`Cache.kt`)
- `Tags.kt` (pure tag engine), `TagSave.kt` (safe replace), `TagEditor.kt`, `Editing.kt`
- `Lrc.kt`, `LrcFiles.kt`, `LrcEditor.kt`; `Queues.kt`, `QueueBar.kt`; `Effects.kt`, `EqMath.kt`, `EqSettings.kt`
- `Strings.kt`: every visible string goes through `tr()` and needs a Persian entry (a test checks it)
- `PlaybackService.kt`: ExoPlayer, media session, notification buttons, volume/headphone/sleep logic
- `Player.kt`: full screen player
- `Settings.kt`: settings page. `Lyrics.kt`: `.lrc` lyrics
- `Folders.kt`, `Queue.kt`, `Playlists.kt`, `Backup.kt`, `Widget.kt`, `WidgetSettings.kt`: one feature each
- Libraries have thousands of tracks: memoize filters and sorts, never walk the whole queue per frame.
- State lives in SharedPreferences `"s"`; UI and service sync through it.

## Rules
- Kotlin + Compose + Media3 only, no WebView. Keep it light on RAM.
- minSdk 26: guard any newer API.
- Black/white/neutral colors only, no accent color. Fonts: Instrument Serif and Geist.
- Feature bar: should not fall behind Musicolet.
- Reply to the owner in Persian.

## Editing files
Never write to a song directly. Go through `TagSave`, and keep the checks in `verifyTags`.
Files without `androidx`/`android` imports are compiled and tested without an SDK; keep logic there.

## Build and release
No local Android SDK is assumed; GitHub Actions (`.github/workflows/android.yml`) builds the APK.
The owner works from a phone and pushes with Termux. Bump `versionCode`/`versionName` on each change.
