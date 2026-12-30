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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val covers = android.util.LruCache<Long, ImageBitmap>(80)
fun forgetCover(id: Long) { covers.remove(id) }
@Composable
fun Btn(icon: ImageVector, label: String, on: Boolean = false, click: () -> Unit) {
    IconButton(click) { Icon(icon, label, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)) }
}

@Composable
fun Cover(track: Track, modifier: Modifier, size: Int = 256) {
    val context = LocalContext.current
    // only list thumbnails are cached; the big cover of the player is loaded when shown
    val small = covers.get(track.id)
    val image by produceState(small, track.id, size, TagJob.version) {
        value = covers.get(track.id)
        if (value != null && size <= 256) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 29 && track.id !in TagJob.edited) context.contentResolver.loadThumbnail(track.uri, Size(size, size), null).asImageBitmap()
                else embeddedCover(context, track.uri, size)
            }.getOrNull()
        }
        if (loaded != null) {
            if (size <= 256) covers.put(track.id, loaded)
            value = loaded
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Text(track.album.take(1), fontFamily = Serif, fontSize = if (size > 256) 96.sp else 22.sp)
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
