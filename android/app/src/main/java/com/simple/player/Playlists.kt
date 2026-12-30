package com.simple.player

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun load(c: Context) = decodePlaylists(prefs(c).getString("playlists", "{}")!!)

private fun store(c: Context, lists: Map<String, List<Long>>) = prefs(c).edit().putString("playlists", encodePlaylists(lists)).apply()

@Composable
fun TrackMenu(track: Track, next: () -> Unit, queue: () -> Unit, add: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Btn(Icons.Outlined.MoreVert, "More") { open = true }
        DropdownMenu(open, { open = false }) {
            listOf("Play next" to next, "Add to queue" to queue, "Add to playlist" to add, "Edit info" to { Editors.tags = listOf(track) }).forEach { (name, run) ->
                DropdownMenuItem({ Text(name) }, { open = false; run() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPicker(songs: List<Track>, close: () -> Unit) {
    val context = LocalContext.current
    val lists = remember { load(context) }
    var naming by remember { mutableStateOf(false) }
    val ids = songs.map { it.id }
    fun add(to: String) {
        val old = lists[to].orEmpty()
        val all = addUnique(old, ids)
        store(context, lists + (to to all))
        Toast.makeText(context, "${all.size - old.size} added to $to", Toast.LENGTH_SHORT).show()
        close()
    }
    if (naming) NameDialog(lists.keys, { naming = false }) { add(it) }
    ModalBottomSheet(close) {
        Text("Add to playlist", Modifier.padding(horizontal = 16.dp), fontSize = 22.sp)
        Text(if (songs.size == 1) songs[0].title else "${songs.size} songs", Modifier.padding(horizontal = 16.dp),
            maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            item { FolderLine("New playlist", Icons.Outlined.Add) { naming = true } }
            items(lists.keys.toList()) { name ->
                val done = lists[name].orEmpty().containsAll(ids)
                FolderLine("$name (${lists[name]!!.size})", if (done) Icons.Outlined.Check else Icons.Outlined.LibraryMusic) { add(name) }
            }
        }
    }
}

@Composable
private fun NameDialog(taken: Set<String>, close: () -> Unit, done: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val clean = name.trim()
    val free = clean.isNotEmpty() && clean !in taken && clean != LIKED && clean != RECENT
    AlertDialog(
        onDismissRequest = close,
        title = { Text("New playlist") },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("Name") }) },
        confirmButton = { TextButton({ close(); done(clean) }, enabled = free) { Text("Create") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

private const val LIKED = "Liked songs"
private const val RECENT = "Recently played"

@Composable
fun PlaylistsPage(tracks: List<Track>, favorites: Set<String>, opened: String?, open: (String?) -> Unit, play: (List<Track>, Int) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var lists by remember { mutableStateOf(load(context)) }
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    fun save(new: Map<String, List<Long>>) { lists = new; store(context, new) }
    var naming by remember { mutableStateOf(false) }
    if (naming) NameDialog(lists.keys, { naming = false }) { save(lists + (it to emptyList())); open(it) }
    val state = rememberLazyListState()
    FastScroll(state, modifier) {
    LazyColumn(Modifier.fillMaxSize(), state) {
        if (opened == null) {
            item { Button({ naming = true }, Modifier.padding(horizontal = 16.dp)) { Text("New playlist") } }
            item { FolderLine("$LIKED (${favorites.size})", Icons.Filled.Favorite) { open(LIKED) } }
            item { FolderLine(RECENT, Icons.Outlined.History) { open(RECENT) } }
            items(lists.keys.toList()) { FolderLine("$it (${lists[it]!!.size})", Icons.Outlined.LibraryMusic) { open(it) } }
            item { Text("Add songs from a track's menu, or a whole folder with the button next to it.", Modifier.padding(16.dp)) }
        } else {
            val songs = when (opened) {
                LIKED -> tracks.filter { "${it.id}" in favorites }
                RECENT -> idList(prefs(context).getString("recent", "")!!).mapNotNull { byId[it] }
                else -> lists[opened].orEmpty().mapNotNull { byId[it] }
            }
            val own = opened != LIKED && opened != RECENT
            item {
                Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    Btn(Icons.Outlined.ArrowBack, "Back") { open(null) }
                    Button({ play(songs, 0) }, enabled = songs.isNotEmpty()) { Text("Play") }
                    OutlinedButton({ play(songs.shuffled(), 0) }, enabled = songs.isNotEmpty()) { Text("Shuffle") }
                    if (own) TextButton({ save(lists - opened); open(null) }) { Text("Delete") }
                }
                Text(opened, Modifier.padding(16.dp))
            }
            itemsIndexed(songs) { i, t ->
                Line(t, t.title, t.artist, actions = {
                    if (own) Btn(Icons.Outlined.Close, "Remove") { save(lists + (opened to (lists[opened].orEmpty() - t.id))) }
                }) { play(songs, i) }
            }
        }
    }
    }
}
