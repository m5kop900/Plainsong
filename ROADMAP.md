# Roadmap

## 1. Stability (first)
- [ ] Green CI and a pass on a real device for every feature
- [ ] Confirm folders open and stay open
- [ ] Confirm tap on a track starts playback
- [ ] Fixed signing key set up, updates install over the old version (CI support is done)
- [x] Unit tests for folder, playlist and backup logic

## 2. Built-in editors
### Metadata editor
- [ ] Edit title, artist, album, album artist, year, genre, track number
- [ ] Change the embedded cover
- [ ] Batch edit a whole album or folder
- [ ] Ask for write access (scoped storage) and rescan after saving
- [ ] Never lose audio data: write to a temporary copy first

### .lrc maker and editor
- [ ] Paste or type plain lyrics
- [ ] Tap to sync: play the song and stamp each line
- [ ] Edit lines and timestamps, shift all by an offset
- [ ] Step back a few seconds and slow playback while syncing
- [ ] Preview, then save next to the song with the same name (needs write access to the music folder)
- [ ] Open the editor from the lyrics screen

## 3. Large libraries
- [ ] Cache the library instead of querying MediaStore on each start
- [ ] Fast scroller

## 4. Parity with the desktop app and Musicolet
- [ ] Recently played
- [ ] Rename / reorder playlists, change covers
- [ ] Built-in equalizer with presets
- [ ] Embedded lyrics
- [ ] Multiple queues

## 5. Polish
- [ ] Widget preview and responsive sizes
- [ ] Persian and English strings
- [ ] Split MainActivity into screens
