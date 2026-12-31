# Roadmap

A box is ticked only after real verification. "(written)" means the code is in v0.19 but was not compiled or tried on a phone yet.

## 1. Stability (first)
- [ ] Green CI and a pass on a real device for every feature
- [ ] Confirm folders open and stay open
- [ ] Confirm tap on a track starts playback
- [ ] Fixed signing key set up, updates install over the old version (CI support is done)
- [x] Unit tests for folder, playlist and backup logic

## 2. Built-in editors
### Metadata editor
- [ ] Edit title, artist, album, album artist, year, genre, track number (written)
- [ ] Change the embedded cover (written)
- [ ] Batch edit a whole album or folder (written)
- [ ] Ask for write access (scoped storage) and rescan after saving (written)
- [ ] Never lose audio data: write to a temporary copy first (written; the tag engine is tested on MP3, FLAC and M4A, the on-phone replace step is not)

### .lrc maker and editor
- [ ] Paste or type plain lyrics (written)
- [ ] Tap to sync: play the song and stamp each line (written)
- [ ] Edit lines and timestamps, shift all by an offset (written)
- [ ] Step back a few seconds and slow playback while syncing (written)
- [ ] Preview, then save next to the song with the same name (needs write access to the music folder) (written)
- [ ] Open the editor from the lyrics screen (written)

## 3. Large libraries
- [ ] Cache the library instead of querying MediaStore on each start (written)
- [ ] Fast scroller (written)

## 4. Parity with the desktop app and Musicolet
- [ ] Recently played (written)
- [ ] Rename / reorder playlists, change covers (written)
- [ ] Built-in equalizer with presets (written)
- [ ] Embedded lyrics (written)
- [ ] Multiple queues (written)

## 5. Polish
- [ ] Widget preview and responsive sizes (written)
- [ ] Persian and English strings (written)
- [ ] Split MainActivity into screens (written)
