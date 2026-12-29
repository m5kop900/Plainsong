# Handoff (v0.18)

## Done
Albums and folder views, search, sort, queue (drag, play next, remove), playlists, favorites, lyrics (.lrc), settings,
backup export/import, notification buttons, configurable widget (`Widget.kt`, `WidgetSettings.kt`).
v0.18: redesigned full player in `Player.kt` (not compiled locally, untested on device).
v0.17: tap handlers read the current player; backup keeps clips under 30 s; pure logic moved to `Library.kt`
with tests in `app/src/test` (CI runs them before building).

## Verify first
- CI was green up to run 15 (before v0.17). Check the run for v0.17: the app itself was not compiled locally
  (no Android SDK reachable); only `Library.kt` and its tests were.
- Untested on device: widget, backup, playlists, folder page, Android 8/9 paths.
- "Tap does not start playing": cause still unconfirmed.
- "Opening a folder jumps straight back": no cause found in the v0.16 code; waiting for a device test.
- Signing secrets `SIGNING_KEY` / `SIGNING_PASSWORD`: not confirmed to be set.

## Noticed, not changed
- Folders view with no chosen folder lists internal storage only, not the SD card.
- With a music folder chosen, Home has no Favorites row (still under Playlists), and the old folder code
  in `MainActivity.kt` is unreachable.

## Next
Finish section 1 of `ROADMAP.md` after the device test, then section 2 (editors).
