package com.simple.player

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.foundation.Image
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun order(c: Context): List<String> = runCatching {
    val a = JSONArray(prefs(c).getString("playlistOrder", "[]")!!)
    List(a.length()) { a.getString(it) }
}.getOrDefault(emptyList())

private fun load(c: Context): Map<String, List<Long>> {
    val lists = decodePlaylists(prefs(c).getString("playlists", "{}")!!)
    return ordered(lists.keys, order(c)).associateWith { lists.getValue(it) }
}

private fun store(c: Context, lists: Map<String, List<Long>>) = prefs(c).edit()
    .putString("playlists", encodePlaylists(lists)).putString("playlistOrder", JSONArray(lists.keys.toList()).toString()).apply()

private fun coverDir(c: Context) = File(c.filesDir, "playlist-covers").apply { mkdirs() }

/** playlist name to picture file name */
private fun coverNames(c: Context): Map<String, String> = runCatching {
    val json = JSONObject(prefs(c).getString("plCovers", "{}")!!)
    json.keys().asSequence().map { it.toString() }.associateWith { json.getString(it) }
}.getOrDefault(emptyMap())

private fun storeCovers(c: Context, names: Map<String, String>) {
    prefs(c).edit().putString("plCovers", JSONObject(names).toString()).apply()
    coverDir(c).listFiles()?.filter { it.name !in names.values }?.forEach { it.delete() }
}

/** the chosen cover of a playlist, otherwise made from its songs */
@Composable
fun PlaylistArt(songs: List<Track>, name: String, modifier: Modifier) {
    val context = LocalContext.current
    val file = remember(name) { coverNames(context)[name]?.let { File(coverDir(context), it) } }
    val image = remember(file?.path) { file?.let { runCatching { decodeSampled(it.readBytes(), 128)?.asImageBitmap() }.getOrNull() } }
    if (image != null) Image(image, null, modifier, contentScale = ContentScale.Crop) else Art(songs, name, modifier)
}

@Composable
fun TrackMenu(track: Track, next: () -> Unit, queue: () -> Unit, add: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Btn(Icons.Outlined.MoreVert, tr("More")) { open = true }
        DropdownMenu(open, { open = false }) {
            listOf(tr("Play next") to next, tr("Add to queue") to queue, tr("Add to playlist") to add, tr("Edit info") to { Editors.tags = listOf(track) }).forEach { (name, run) ->
                DropdownMenuItem({ Text(name) }, { open = false; run() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPicker(songs: List<Track>, tracks: List<Track>, close: () -> Unit) {
    val context = LocalContext.current
    val lists = remember { load(context) }
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    var naming by remember { mutableStateOf(false) }
    val ids = songs.map { it.id }
    fun add(to: String) {
        val old = lists[to].orEmpty()
        val all = addUnique(old, ids)
        store(context, lists + (to to all))
        Toast.makeText(context, tr("%s added to %s", all.size - old.size, to), Toast.LENGTH_SHORT).show()
        close()
    }
    if (naming) NameDialog(lists.keys, { naming = false }) { add(it) }
    ModalBottomSheet(close) {
        Text(tr("Add to playlist"), Modifier.padding(horizontal = 16.dp), fontSize = 22.sp)
        Text(if (songs.size == 1) songs[0].title else tr("%s songs", songs.size), Modifier.padding(horizontal = 16.dp),
            maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            item { FolderLine(tr("New playlist"), Icons.Outlined.Add) { naming = true } }
            items(lists.keys.toList()) { name ->
                val done = lists[name].orEmpty().containsAll(ids)
                Row(Modifier.fillMaxWidth().clickable { add(name) }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlaylistArt(lists[name].orEmpty().mapNotNull { byId[it] }, name, Modifier.size(44.dp))
                    Text("$name (${lists[name]!!.size})", Modifier.weight(1f).padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (done) Icon(Icons.Outlined.Check, null)
                }
            }
        }
    }
}

@Composable
private fun NameDialog(taken: Set<String>, close: () -> Unit, initialName: String = "", done: (String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    val clean = name.trim()
    val free = clean.isNotEmpty() && clean !in taken && clean != LIKED && clean != RECENT
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr(if (initialName.isEmpty()) "New playlist" else "Rename playlist")) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text(tr("Name")) }) },
        confirmButton = { TextButton({ close(); done(clean) }, enabled = free) { Text(tr(if (initialName.isEmpty()) "Create" else "Rename")) } },
        dismissButton = { TextButton(close) { Text(tr("Cancel")) } })
}

private const val LIKED = "Liked songs"
private const val RECENT = "Recently played"

@Composable
private fun Menu(items: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Btn(Icons.Outlined.MoreVert, tr("More")) { open = true }
        DropdownMenu(open, { open = false }) {
            items.forEach { (name, run) -> DropdownMenuItem({ Text(name) }, { open = false; run() }) }
        }
    }
}

@Composable
private fun PlaylistLine(name: String, songs: List<Track>, count: Int, menu: List<Pair<String, () -> Unit>>, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
        PlaylistArt(songs, name, Modifier.size(44.dp))
        Text("$name ($count)", Modifier.weight(1f).padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Menu(menu)
    }
}

@Composable
fun PlaylistsPage(tracks: List<Track>, favorites: Set<String>, opened: String?, open: (String?) -> Unit, play: (List<Track>, Int) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf(load(context)) }
    var covers by remember { mutableStateOf(coverNames(context)) }
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    fun save(new: Map<String, List<Long>>) { lists = new; store(context, new) }
    fun saveCovers(new: Map<String, String>) { covers = new; storeCovers(context, new) }
    var naming by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var picture by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val name = picture
        if (uri != null && name != null) scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { File(coverDir(context), "${System.currentTimeMillis()}").apply { writeBytes(TagSave.cover(context, uri).data) } }.getOrNull()
            }
            if (file != null) saveCovers(coverNames(context) + (name to file.name))
            else Toast.makeText(context, tr("That picture could not be read"), Toast.LENGTH_SHORT).show()
        }
    }
    if (naming) NameDialog(lists.keys, { naming = false }) { save(lists + (it to emptyList())); open(it) }
    renaming?.let { old ->
        NameDialog(lists.keys, { renaming = null }, old) { new ->
            save(lists.entries.associate { (if (it.key == old) new else it.key) to it.value })
            covers[old]?.let { saveCovers(covers - old + (new to it)) }
            if (opened == old) open(new)
        }
    }
    fun shift(name: String, by: Int) {
        val names = lists.keys.toList()
        save(moved(names, names, name, by).associateWith { lists.getValue(it) })
    }
    fun menu(name: String): List<Pair<String, () -> Unit>> = listOfNotNull(
        tr("Rename") to { renaming = name },
        tr("Move up") to { shift(name, -1) },
        tr("Move down") to { shift(name, 1) },
        tr("Change cover") to { picture = name; pick.launch("image/*") },
        if (name in covers) tr("Remove cover") to { saveCovers(covers - name) } else null,
        tr("Delete") to { save(lists - name); saveCovers(covers - name); if (opened == name) open(null) }
    )
    val state = rememberLazyListState()
    FastScroll(state, modifier) {
    LazyColumn(Modifier.fillMaxSize(), state) {
        if (opened == null) {
            item { Button({ naming = true }, Modifier.padding(horizontal = 16.dp)) { Text(tr("New playlist")) } }
            item { ArtLine(tracks.filter { "${it.id}" in favorites }, tr(LIKED), "${tr(LIKED)} (${favorites.size})") { open(LIKED) } }
            item { ArtLine(idList(prefs(context).getString("recent", "")!!).mapNotNull { byId[it] }, tr(RECENT), tr(RECENT)) { open(RECENT) } }
            items(lists.keys.toList(), key = { "p$it" }) { name ->
                // reading covers[name] redraws the row when the chosen cover changes
                key(covers[name]) { PlaylistLine(name, lists[name].orEmpty().mapNotNull { byId[it] }, lists[name].orEmpty().size, menu(name)) { open(name) } }
            }
            item { Text(tr("Add songs from a track's menu, or a whole folder with the button next to it."), Modifier.padding(16.dp)) }
        } else {
            val songs = when (opened) {
                LIKED -> tracks.filter { "${it.id}" in favorites }
                RECENT -> idList(prefs(context).getString("recent", "")!!).mapNotNull { byId[it] }
                else -> lists[opened].orEmpty().mapNotNull { byId[it] }
            }
            val own = opened != LIKED && opened != RECENT
            item {
                Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Btn(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back")) { open(null) }
                    Button({ play(songs, 0) }, enabled = songs.isNotEmpty()) { Text(tr("Play")) }
                    OutlinedButton({ play(songs.shuffled(), 0) }, enabled = songs.isNotEmpty()) { Text(tr("Shuffle")) }
                    Spacer(Modifier.weight(1f))
                    if (own) Menu(menu(opened))
                }
                Text(if (own) opened else tr(opened), Modifier.padding(16.dp))
            }
            itemsIndexed(songs) { i, t ->
                fun change(by: Int) = save(lists + (opened to moved(lists[opened].orEmpty(), songs.map { it.id }, t.id, by)))
                Line(t, t.title, t.artist, actions = {
                    if (own) Menu(listOf(tr("Move up") to { change(-1) }, tr("Move down") to { change(1) },
                        tr("Remove") to { save(lists + (opened to (lists[opened].orEmpty() - t.id))) }))
                }) { play(songs, i) }
            }
        }
    }
    }
}
