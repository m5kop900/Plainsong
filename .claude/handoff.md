# Handoff (v0.33)

## v0.33
Notifications open the app. Connected page: one card holds the host, disconnect and the Albums/Folders/Playlists/Songs strip.
The host is pinged every 5 s; two misses show it as disconnected until it answers. Not compiled or tested on a device.

## v0.32
Notification: shuffle and repeat come first (Android 13+ shows two extra buttons, so the heart is hidden there).
Connected page keeps folder, album and scroll place (state moved out of the composition).
Share server has `/api/cover/<id>` and `/api/lyrics/<id>`; the phone client uses them. zen-ith4/simpel-musicplayer
does not serve them yet. Not compiled or tested on a device.

## v0.31
Title row on top (refresh at its end), search under it; sorting moved into a button inside the search field.
Network: Connected/Share chips sit beside the title, the top search searches the connected host. Not compiled or tested on a device.

## v0.30
A host's songs now stay in queues across queue switches and restarts (saved by address with title and artist).
They still need the host to be sharing to play. Not compiled or tested on a device.

## v0.29
Queue showed "?" for a connected host's songs: rows were looked up by id, but their media id is the address.
Not compiled or tested on a device.

## v0.28
Notification clock and seek bar are re-sent after jumps and every 5 s (`sync` in `PlaybackService.kt`), for a
reported mismatch. Cause read from Media3 1.5.1 sources, not reproduced. Not compiled or tested on a device.

## v0.27
ReplayGain is off by default (Settings switch, `rgOn`); when on, the player shows a small button for Track/Album.
It now turns quiet songs up too (LoudnessEnhancer). Not compiled or tested on a device.

## v0.26
Full screen player has volume, output device and ReplayGain (`Sound.kt`, `ReplayGain.kt`). Not compiled or tested on a device.

## v0.25
Settings centred. Albums, folders, playlists and share picker rows show artwork (`Art`: 1-4 covers, else first
letter). Not compiled or tested on a device. Open question for the owner: Home like the desktop Simple's Home.

## v0.24
The library answer carries each track's `folder`; the connected page browses folders.

## v0.23
Connected page redesigned like Home (kinds, action bar, rows with covers); new connect form. Not seen on a device.

## v0.22
Queue clear button. Downloads go through `DownloadService.kt` (3 at a time, progress, cancel, skips files
already there) instead of DownloadManager. Reported crash during a 500-song download: cause not confirmed.

## v0.21
Albums home has the same bulk actions as folders; Favorites rows removed (Liked songs playlist).
Share picker lists folders and lets the user choose which kinds are shown. Not tested on a device.

## v0.20
LAN/Tailscale sharing (`ShareServer.kt`, `ShareService.kt`, `Network.kt`), port 47800, protocol shared with
zen-ith4/simpel-musicplayer. Not compiled as an app or tested on a device.

## Done in v0.19 (every roadmap item is written)
Diagnostic log (Settings), tag/cover/batch editor, `.lrc` maker, library cache, fast scroller, recently played,
playlist rename/reorder/covers, equalizer, embedded lyrics, multiple queues, widget preview and sizes,
Persian/English with a language setting, `MainActivity.kt` split.

## What was verified, and what was not
- Verified without an SDK: `./gradlew`-free run of all unit tests with kotlinc 2.0.21; tag output of MP3 (2.3, 2.4),
  FLAC, AAC and ALAC M4A checked with mutagen, decoded audio identical in ffmpeg.
- Type-checked against android.jar 35: the files that only use the Android framework.
- NOT compiled: everything that imports androidx (all Compose UI, service, widget). The first CI run is the first compile.
- Nothing was tried on a phone.
- CI was green on run 16 (v0.18).

## Open
- "Tap does not start playing" and "opening a folder jumps back": cause unknown. Ask for the diagnostic log
  (Settings, Copy diagnostic log) right after it happens.
- Signing secrets: not confirmed to be set.

## Limits, noticed
- Editing tags covers MP3, FLAC and M4A only. On Android 8-10, files on an SD card cannot be saved.
- ID3v1 tags are folded into ID3v2 and removed when a file is edited.
- Playlist covers are not part of the backup export.
- Folders view with no chosen folder lists internal storage only.
- With a music folder chosen, Home has no Favorites row, and the old folder code in `App.kt` is unreachable.

## Next
Fix whatever CI reports, then the owner's device test.
