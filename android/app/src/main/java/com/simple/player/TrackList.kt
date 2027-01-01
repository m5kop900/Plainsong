package com.simple.player

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

data class Track(val id: Long, val title: String, val artist: String, val album: String, val uri: Uri, val path: String = "", val duration: Long = 0, val added: Long = 0)

private fun Track.row() = Row(id, title, artist, album, path, duration, added)
private fun Row.track() = Track(id, title, artist, album, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id), path, duration, added)

private fun cacheFile(c: Context) = java.io.File(c.filesDir, "library.bin")

/** changes whenever the settings or Android's media index do; Android 10 and older cannot tell, so they always query */
private fun libraryStamp(c: Context): String? {
    if (Build.VERSION.SDK_INT < 30) return null
    val volumes = MediaStore.getExternalVolumeNames(c).sorted()
        .joinToString { "$it:${MediaStore.getVersion(c, it)}:${MediaStore.getGeneration(c, it)}" }
    return "${prefs(c).getString("folder", "")}|${prefs(c).getBoolean("hideShort", false)}|$volumes"
}

/** the library of the last run, shown at once while it is checked */
fun cachedTracks(c: Context): List<Track> = readCache(cacheFile(c))?.second?.map { it.track() }.orEmpty()

/** reuses the cache when nothing has changed; [force] queries anyway (the refresh button) */
fun library(c: Context, force: Boolean): List<Track> {
    val stamp = runCatching { libraryStamp(c) }.getOrNull()
    if (!force && stamp != null) readCache(cacheFile(c))?.let { (old, rows) -> if (old == stamp) return rows.map { it.track() } }
    val tracks = loadTracks(c)
    runCatching { writeCache(cacheFile(c), stamp.orEmpty(), tracks.map { it.row() }) }
    return tracks
}

fun loadTracks(c: Context, all: Boolean = false): List<Track> {
    val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val modern = Build.VERSION.SDK_INT >= 29
    val cols = arrayOf("_id", "title", "artist", "album", if (modern) "relative_path" else "_data", if (modern) "volume_name" else "_data", "_display_name", "duration", "date_added")
    val folder = if (all) "" else prefs(c).getString("folder", "")!!
    val out = mutableListOf<Track>()
    c.contentResolver.query(base, cols, "is_music != 0" + if (!all && prefs(c).getBoolean("hideShort", false)) " AND duration >= 30000" else "", null, "album, track, title")?.use {
        while (it.moveToNext()) {
            // Android 8 and 9 have no relative path or volume columns, so derive both from the full path
            val data = if (modern) "" else it.getString(4) ?: ""
            val (volumeName, relative) = if (modern) (it.getString(5) ?: "") to (it.getString(4) ?: "") else legacyLocation(data)
            if (!inChosenFolder(folder, volumeName, relative)) continue
            val id = it.getLong(0)
            out += Track(id, it.getString(1) ?: "?", it.getString(2) ?: "Unknown artist", it.getString(3) ?: "Unknown album", ContentUris.withAppendedId(base, id),
                (if (volumeName == "external_primary") "primary" else volumeName.uppercase()) + ":" + relative + (it.getString(6) ?: ""),
                it.getLong(7), it.getLong(8))
        }
    }
    return out
}

/** titles and artists of the host's songs among [items], to be saved with a queue */
fun remoteNames(items: List<MediaItem>) = items.filter { isRemote(it.mediaId) }
    .associate { it.mediaId to (it.mediaMetadata.title?.toString().orEmpty() to it.mediaMetadata.artist?.toString().orEmpty()) }

/** a saved queue entry as the player takes it */
fun savedItem(id: String, remote: Map<String, Pair<String, String>>): MediaItem {
    val uri = if (isRemote(id)) Uri.parse(id) else ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id.toLong())
    val names = remote[id]
    return MediaItem.Builder().setMediaId(id).setUri(uri)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(names?.first).setArtist(names?.second)
            .setArtworkUri(if (isRemote(id)) Uri.parse(extraUrl(id, "cover")) else null).build()).build()
}

/** stands in for a host's song that is queued while the host is not connected; ids below zero mean "not on this phone" */
fun remoteTrack(item: MediaItem) = Track(-1L - (item.mediaId.hashCode().toLong() and 0xffffffffL), item.mediaMetadata.title?.toString() ?: "?",
    item.mediaMetadata.artist?.toString().orEmpty(), "", Uri.parse(item.mediaId))

/** the host's address for a song's "cover" or "lyrics", made from the address it streams from */
fun extraUrl(track: String, kind: String) = track.replaceFirst("/api/track/", "/api/$kind/")

fun Track.item() = MediaItem.Builder().setMediaId(if (id < 0) uri.toString() else id.toString()).setUri(uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist)
        .setArtworkUri(if (id < 0) Uri.parse(extraUrl(uri.toString(), "cover")) else null).build()).build()
