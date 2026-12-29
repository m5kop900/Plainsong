package com.simple.player

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/** playlists are kept as {"name": [track ids]} */
private fun load(c: Context): Map<String, List<Long>> {
    val json = JSONObject(prefs(c).getString("playlists", "{}")!!)
    return json.keys().asSequence().associateWith { name -> json.getJSONArray(name).let { a -> List(a.length()) { a.getLong(it) } } }
}

private fun store(c: Context, lists: Map<String, List<Long>>) {
    val json = JSONObject()
    lists.forEach { (name, ids) -> json.put(name, JSONArray(ids)) }
    prefs(c).edit().putString("playlists", json.toString()).apply()
}

@Composable
fun TrackMenu(next: () -> Unit, queue: () -> Unit, add: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Btn(Icons.Outlined.MoreVert, "More") { open = true }
        DropdownMenu(open, { open = false }) {
            listOf("Play next" to next, "Add to queue" to queue, "Add to playlist" to add).forEach { (name, run) ->
                DropdownMenuItem({ Text(name) }, { open = false; run() })
            }
        }
    }
}

@Composable
fun PlaylistPicker(track: Track, close: () -> Unit) {
    val context = LocalContext.current
    val lists = remember { load(context) }
    var name by remember { mutableStateOf("") }
    fun add(to: String) {
        store(context, lists + (to to (lists[to].orEmpty() - track.id + track.id)))
        close()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Add to playlist") },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    items(lists.keys.toList()) { Text(it, Modifier.fillMaxWidth().clickable { add(it) }.padding(vertical = 12.dp)) }
                }
                OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("New playlist name") })
            }
        },
        confirmButton = { TextButton({ add(name.trim()) }, enabled = name.isNotBlank()) { Text("Create and add") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

private const val LIKED = "Liked songs"

@Composable
fun PlaylistsPage(tracks: List<Track>, favorites: Set<String>, opened: String?, open: (String?) -> Unit, play: (List<Track>, Int) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var lists by remember { mutableStateOf(load(context)) }
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    fun save(new: Map<String, List<Long>>) { lists = new; store(context, new) }
    LazyColumn(modifier) {
        if (opened == null) {
            item { FolderLine("$LIKED (${favorites.size})", Icons.Filled.Favorite) { open(LIKED) } }
            items(lists.keys.toList()) { FolderLine("$it (${lists[it]!!.size})", Icons.Outlined.LibraryMusic) { open(it) } }
            item { Text("To create a playlist, open a track's menu and choose Add to playlist.", Modifier.padding(16.dp)) }
        } else {
            val songs = if (opened == LIKED) tracks.filter { "${it.id}" in favorites } else lists[opened].orEmpty().mapNotNull { byId[it] }
            item {
                Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    Btn(Icons.Outlined.ArrowBack, "Back") { open(null) }
                    Button({ play(songs, 0) }, enabled = songs.isNotEmpty()) { Text("Play") }
                    OutlinedButton({ play(songs.shuffled(), 0) }, enabled = songs.isNotEmpty()) { Text("Shuffle") }
                    if (opened != LIKED) TextButton({ save(lists - opened); open(null) }) { Text("Delete") }
                }
                Text(opened, Modifier.padding(16.dp))
            }
            itemsIndexed(songs) { i, t ->
                Line(t, t.title, t.artist, actions = {
                    if (opened != LIKED) Btn(Icons.Outlined.Close, "Remove") { save(lists + (opened to (lists[opened].orEmpty() - t.id))) }
                }) { play(songs, i) }
            }
        }
    }
}
