package com.simple.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

@Composable
fun FolderActions(track: Track, liked: Boolean, like: () -> Unit, next: () -> Unit, queue: () -> Unit, add: () -> Unit) {
    Btn(if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, tr("Favorite"), click = like)
    TrackMenu(track, next, queue, add)
}

/** where the user is; kept outside the composition so that nothing redrawing the screen can reset it */
private var openFolder by mutableStateOf("")

/** one folder as it is on disk: subfolders first, then its songs */
@Composable
fun FolderPage(
    tracks: List<Track>, root: String, covered: Boolean, sort: String, setSort: (String) -> Unit,
    player: Player?, play: (List<Track>, Int) -> Unit, actions: @Composable (Track) -> Unit, current: Track?, addAll: (List<Track>) -> Unit, modifier: Modifier
) {
    val context = LocalContext.current
    val dir = openFolder.takeIf { it.startsWith(root) } ?: root
    fun open(path: String, why: String) { Diag.log("folder $why: depth ${path.count { it == '/' }}"); openFolder = path }
    BackHandler(!covered && dir != root) { open(parentOf(dir), "system back") }
    // a page that reappears at the root without a "back" line in the log was reset, not navigated
    DisposableEffect(Unit) { Diag.log("folder page shown, depth ${dir.count { it == '/' }}"); onDispose { Diag.log("folder page removed") } }
    val inside = remember(tracks, dir) { tracks.filter { it.path.startsWith(dir) } }
    val split = remember(inside) { splitFolder(inside, dir) { it.path } }
    val folders = remember(split, sort) { split.first.toList().let { all ->
        when (sort) {
            "Newest" -> all.sortedByDescending { f -> f.second.maxOf { it.added } }
            "Longest" -> all.sortedByDescending { f -> f.second.sumOf { it.duration } }
            else -> all.sortedBy { it.first.lowercase() }
        }
    }
    }
    val songs = remember(split, sort) { split.second.let { list ->
        when (sort) {
            "Title" -> list.sortedBy { it.title.lowercase() }
            "Artist" -> list.sortedBy { it.artist.lowercase() }
            "Newest" -> list.sortedByDescending { it.added }
            "Longest" -> list.sortedByDescending { it.duration }
            else -> list
        }
    }
    }
    fun queue(at: Int, label: String) {
        player?.run { addMediaItems(at, inside.map { it.item() }); prepare() }
        Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
    }
    Column(modifier) {
        if (dir != root) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(dir.substringAfter(':').trimEnd('/'), Modifier.weight(1f))
            Btn(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back")) { open(parentOf(dir), "back button") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Button({ player?.shuffleModeEnabled = false; play(inside.shuffled(), 0) }, enabled = inside.isNotEmpty()) { Text(tr("Shuffle")) }
            OutlinedButton({ queue(player?.run { if (mediaItemCount == 0) 0 else currentMediaItemIndex + 1 } ?: 0, tr("Playing next")) }) { Text(tr("Play next")) }
            OutlinedButton({ queue(player?.mediaItemCount ?: 0, tr("Added to queue")) }) { Text(tr("Add to queue")) }
            OutlinedButton({ addAll(inside) }, enabled = inside.isNotEmpty()) { Text(tr("Add to playlist")) }
            OutlinedButton({ Editors.tags = inside }, enabled = inside.isNotEmpty()) { Text(tr("Edit tags")) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            listOf("Default", "Title", "Artist", "Newest", "Longest").forEach { FilterChip(sort == it, { setSort(it) }, { Text(tr(it)) }) }
        }
        // a fresh list for every folder, so each one starts at the top
        key(dir) {
            val state = rememberLazyListState()
            FastScroll(state, Modifier.weight(1f), { i ->
                if (sort == "Newest" || sort == "Longest") null
                else initial(folders.getOrNull(i)?.first ?: songs.getOrNull(i - folders.size)?.let { if (sort == "Artist") it.artist else it.title })
            }) {
            LazyColumn(Modifier.fillMaxSize(), state) {
                items(folders, key = { "d" + it.first }) { (name, list) -> FolderLine("$name (${list.size})", Icons.Outlined.Folder, { Btn(Icons.Outlined.PlaylistAdd, tr("Add folder to playlist")) { addAll(list) } }) { open("$dir$name/", "open") } }
                itemsIndexed(songs, key = { _, t -> t.id }) { i, t -> Line(t, t.title, t.artist, t.id == current?.id, { actions(t) }) { play(songs, i) } }
            }
            }
        }
    }
}
