# iOS port: features and phases

Full = same behaviour. Partial = closest native option. No = iOS forbids it.

| Feature | iOS | Difference |
|---|---|---|
| Whole-phone scan | No | App's Documents folder (visible in Files) plus folders the user picks (security-scoped bookmarks) |
| Albums, folders, search, 5 sort orders, fast scroller, library cache, hide short clips | Full | Within those folders |
| Formats | Partial | MP3, M4A/AAC/ALAC, FLAC, WAV play natively; Ogg Vorbis and .opus need an extra decoder |
| Favorites, playlists (rename, reorder, covers), recently played | Full | |
| Multiple queues, drag reorder, play next, shuffle, repeat, speed | Full | |
| Background playback, headphone unplug pause | Full | |
| Lock screen / Control Center | Partial | Play, pause, next, previous, seek. No favorite/shuffle/repeat buttons |
| Resume on headphone reconnect, pause at zero volume | Partial | Only while iOS keeps the app running |
| Sleep timer | Full | While playing |
| Skip silence | Partial | No system support; needs own processing |
| Built-in equalizer, bass | Full | AVAudioUnitEQ |
| System equalizer button | No | |
| ReplayGain (opt-in, boost and cut) | Full | Own gain with limiter |
| In-app volume slider | Partial | Only the system slider view (MPVolumeView) |
| Output device choice | Partial | System route picker, not our own list |
| Artwork mosaics, embedded covers | Full | |
| Tag, cover and batch editor (MP3, FLAC, M4A), restore after interrupted save | Full | Files in app or picked folders |
| Synced/embedded lyrics, .lrc maker | Full | |
| LAN client: browse, stream, download | Full | Asks for Local Network permission; progress shown in app, not as a notification |
| LAN host | Partial | Serves while in foreground, or in background only while music plays |
| Home screen widget | Partial | WidgetKit (Swift), buttons need iOS 17, no per-second redraw, needs an App Group |
| Widget preview and customisation | Partial | Preview is a drawing, not the real widget |
| Persian/English, RTL, themes, fonts, animations | Full | |
| Backup export/import | Full | Paths must be matched between Android and iOS |
| Diagnostic log | Full | |

## Phases
1. Multiplatform structure, Android green, empty iOS app in Actions. (written)
2. Shared logic and tests: Lrc, queues, playlists, backup, strings, tag engine, share protocol.
3. Library and playback: folders, audio engine, background, lock screen, main screens.
4. a) queues, playlists, favorites b) lyrics and tag editor c) EQ, ReplayGain, sleep, speed
   d) LAN client, then host e) widget f) backup, settings, RTL, app icon.

## Sideloading
- Free Apple ID: the app expires after 7 days; limits on app count and App IDs.
- Widget: AltStore/SideStore can remap App Groups; Sideloadly on a free ID reportedly cannot.
  Phase 4e must ad-hoc sign with entitlements and read the group from ALTAppGroups.
