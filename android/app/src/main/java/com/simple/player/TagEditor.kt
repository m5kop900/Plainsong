package com.simple.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream

fun tagsOf(context: android.content.Context, track: Track): Tags =
    context.contentResolver.openFileDescriptor(track.uri, "r")!!.use { fd -> FileInputStream(fd.fileDescriptor).use { readTags(it.channel) } }

private val singleFields = listOf("Title", "Artist", "Album", "Album artist", "Year", "Genre", "Track number", "Lyrics")
private val batchFields = listOf("Artist", "Album", "Album artist", "Year", "Genre")

private fun field(t: Tags, name: String) = when (name) {
    "Title" -> t.title; "Artist" -> t.artist; "Album" -> t.album; "Album artist" -> t.albumArtist
    "Year" -> t.year; "Genre" -> t.genre; "Track number" -> t.track; else -> t.lyrics
}

private class Loaded(val values: Map<String, String>, val mixed: Set<String>, val picture: Picture?, val problem: String?)

/** edits one song, or the shared fields of many at once */
@Composable
fun TagEditor(tracks: List<Track>, player: Player?, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val one = tracks.size == 1
    val names = if (one) singleFields else batchFields
    val loaded by produceState<Loaded?>(null, tracks) {
        value = withContext(Dispatchers.IO) {
            var problem: String? = null
            var picture: Picture? = null
            val values = mutableMapOf<String, String>()
            val mixed = mutableSetOf<String>()
            var first = true
            tracks.forEach { track ->
                runCatching { tagsOf(context, track) }.onSuccess { t ->
                    if (one) picture = t.picture
                    names.forEach { name ->
                        if (first) values[name] = field(t, name)
                        else if (values[name] != field(t, name)) mixed += name
                    }
                    first = false
                }.onFailure { problem = if (one) tr(it.message.orEmpty()) else tr("Some of these files cannot be edited and will be left as they are.") }
            }
            mixed.forEach { values[it] = "" }
            Loaded(values, mixed, picture, problem)
        }
    }
    val typed = remember(tracks) { mutableStateMapOf<String, String>() }
    var cover by remember(tracks) { mutableStateOf<Picture?>(null) }
    var removeCover by remember(tracks) { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { runCatching { TagSave.cover(context, uri) } }
                .onSuccess { cover = it; removeCover = false }
                .onFailure { Toast.makeText(context, tr(it.message ?: "That picture could not be read"), Toast.LENGTH_LONG).show() }
        }
    }
    val access = rememberWriteAccess()
    BackHandler { close() }

    val data = loaded
    fun changed(name: String) = typed[name]?.takeIf { it != data?.values?.get(name) }
    val edit = TagEdit(title = changed("Title"), artist = changed("Artist"), album = changed("Album"), albumArtist = changed("Album artist"),
        year = changed("Year"), genre = changed("Genre"), track = changed("Track number"), lyrics = changed("Lyrics"),
        picture = cover, removePicture = removeCover)

    // Surface keeps touches from reaching the library underneath
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Column(Modifier.safeDrawingPadding().imePadding()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back"), true, close)
            Text(if (one) tr("Edit info") else tr("Edit %s songs", tracks.size), Modifier.weight(1f).padding(start = 8.dp), fontSize = 22.sp)
            Button({
                access(tracks.map { it.uri }) { TagJob.start(context, player, tracks, edit); close() }
            }, enabled = data != null && !edit.isEmpty && !(one && data.problem != null)) { Text(tr("Save")) }
        }
        if (data == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            data.problem?.let { Text(it) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val shown = cover ?: data.picture?.takeIf { !removeCover }
                val image = remember(shown) {
                    shown?.let { runCatching { decodeSampled(it.data, 256)?.asImageBitmap() }.getOrNull() }
                }
                Box(Modifier.size(96.dp).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
                    if (image != null) Image(image, tr("Cover"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Text(tr(if (removeCover) "No cover" else if (one) "No cover" else "Keep"), fontSize = 12.sp)
                }
                Column(Modifier.padding(start = 12.dp)) {
                    OutlinedButton({ pick.launch("image/*") }) { Text(tr("Choose cover")) }
                    TextButton({ cover = null; removeCover = true }) { Text(tr("Remove cover")) }
                }
            }
            names.forEach { name ->
                OutlinedTextField(typed[name] ?: data.values[name].orEmpty(), { typed[name] = it }, Modifier.fillMaxWidth(),
                    label = { Text(tr(name)) }, singleLine = name != "Lyrics", maxLines = if (name == "Lyrics") 8 else 1,
                    placeholder = { if (name in data.mixed) Text(tr("Several values, kept unless you type")) })
            }
            if (one) Text(tracks[0].path.substringAfter(':'), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    }
}
