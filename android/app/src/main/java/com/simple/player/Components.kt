package com.simple.player

import android.content.Context
import android.net.Uri
import android.os.Build
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Size
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val covers = android.util.LruCache<String, ImageBitmap>(80)
// songs already found to have no picture, so lists do not read them again
private val bare = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
fun forgetCover(id: Long) { covers.remove("$id"); bare.remove("$id") }
// a host's ids start over on every connection, so its songs are known by address
private val Track.coverKey get() = if (id < 0) uri.toString() else "$id"

private fun loadCover(context: Context, track: Track, size: Int): ImageBitmap? = runCatching {
    if (track.id < 0) hostCover(track.uri.toString(), size)
    else if (Build.VERSION.SDK_INT >= 29 && track.id !in TagJob.edited) context.contentResolver.loadThumbnail(track.uri, Size(size, size), null).asImageBitmap()
    else embeddedCover(context, track.uri, size)
}.getOrNull()
/** the host's cover; a host without that address still has the picture inside the file, read only for the big one */
private fun hostCover(track: String, size: Int): ImageBitmap? = runCatching {
    val c = java.net.URL(extraUrl(track, "cover")).openConnection()
    c.connectTimeout = 6000
    c.readTimeout = 15000
    decodeSampled(c.getInputStream().use { it.readBytes() }, size)?.asImageBitmap()
}.getOrNull() ?: if (size <= 256) null else {
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(track, emptyMap())
        reader.embeddedPicture?.let { decodeSampled(it, size)?.asImageBitmap() }
    } finally {
        reader.release()
    }
}

@Composable
fun Btn(icon: ImageVector, label: String, on: Boolean = false, click: () -> Unit) {
    IconButton(click) { Icon(icon, label, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)) }
}

@Composable
fun Cover(track: Track, modifier: Modifier, size: Int = 256) {
    val context = LocalContext.current
    // only list thumbnails are cached; the big cover of the player is loaded when shown
    val small = covers.get(track.coverKey)
    val image by produceState(small, track.coverKey, size, TagJob.version) {
        value = covers.get(track.coverKey)
        if (value != null && size <= 256) return@produceState
        val loaded = withContext(Dispatchers.IO) { loadCover(context, track, size) }
        if (loaded != null) {
            if (size <= 256) covers.put(track.coverKey, loaded)
            value = loaded
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Text(track.title.take(1).uppercase(), fontFamily = Serif, fontSize = if (size > 256) 96.sp else 22.sp)
    }
}

/** picture of a group of songs: up to four of their covers in a square, otherwise the first letter of [name] */
@Composable
fun Art(songs: List<Track>, name: String, modifier: Modifier) {
    val context = LocalContext.current
    // one song of each album first, then others
    val tried = remember(songs) { (songs.distinctBy { it.album }.take(12) + songs.take(12)).distinct().take(12) }
    val pictures by produceState(emptyList<ImageBitmap>(), tried, TagJob.version) {
        val found = mutableListOf<ImageBitmap>()
        for (t in tried) {
            val picture = covers.get(t.coverKey) ?: if (bare.containsKey(t.coverKey)) null else withContext(Dispatchers.IO) {
                loadCover(context, t, 256).also { if (it == null) { if (t.id >= 0) bare.put(t.coverKey, true) } else { covers.put(t.coverKey, it) } }
            }
            if (picture != null && found.none { it.asAndroidBitmap().sameAs(picture.asAndroidBitmap()) }) found += picture
            if (found.size == 4) break
        }
        value = found
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        val count = pictures.size
        if (count == 0) Text(name.take(1).uppercase(), fontFamily = Serif, fontSize = 22.sp)
        else Row(Modifier.fillMaxSize()) {
            // 1 fills the square, 2 are halves, 3 are a half and two quarters, 4 are quarters
            val sides = when (count) {
                1 -> listOf(listOf(0))
                4 -> listOf(listOf(0, 2), listOf(1, 3))
                else -> listOf(listOf(0), (1 until count).toList())
            }
            sides.forEach { side ->
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    side.forEach { Image(pictures[it], null, Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Crop) }
                }
            }
        }
    }
}

/** a row for an album, folder or playlist, with its picture beside the name */
@Composable
fun ArtLine(songs: List<Track>, name: String, title: String, action: @Composable () -> Unit = {}, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(songs, name, Modifier.size(44.dp))
        Text(title, Modifier.weight(1f).padding(start = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        action()
    }
}

@Composable
fun Line(cover: Track, title: String, sub: String, on: Boolean = false, actions: @Composable RowScope.() -> Unit = {}, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(cover, Modifier.size(44.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
            Text(sub, maxLines = 1, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
    }
}

/** cover art stored inside the file, for Android 8 and 9 */
fun embeddedCover(context: Context, uri: Uri, size: Int = 256): ImageBitmap? {
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(context, uri)
        val bytes = reader.embeddedPicture ?: return null
        return decodeSampled(bytes, size)?.asImageBitmap()
    } finally {
        reader.release()
    }
}

fun decodeSampled(bytes: ByteArray, size: Int): android.graphics.Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    options.inSampleSize = maxOf(1, maxOf(options.outWidth, options.outHeight) / size)
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

@Composable
fun FolderLine(name: String, icon: ImageVector, action: @Composable () -> Unit = {}, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null)
        Text(name, Modifier.weight(1f).padding(start = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}
