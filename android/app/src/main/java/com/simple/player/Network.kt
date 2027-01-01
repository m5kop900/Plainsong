package com.simple.player

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** what the connected host shares; kept while the app lives, so playing tracks keep their titles */
object Remote {
    var tracks by mutableStateOf(emptyMap<String, Track>())
    var list by mutableStateOf(emptyList<Track>())
    var playlists by mutableStateOf(emptyMap<String, List<Track>>())
    var name by mutableStateOf("")
    var online by mutableStateOf(true) // false while the host stops answering
    private var host = ""
    var folders = emptyMap<Long, String>() // track id to its folder on the host, "" at the top
        private set
    private var ext = emptyMap<String, String>()

    fun connect(address: String, password: String) {
        var base = address.trim().trimEnd('/').removePrefix("http://")
        if (':' !in base) base += ":$SHARE_PORT"
        base = "http://$base"
        val key = if (password.isEmpty()) "" else "?key=" + URLEncoder.encode(password, "UTF-8")
        fun get(path: String): JSONObject {
            val c = URL(base + path).openConnection() as HttpURLConnection
            c.connectTimeout = 6000
            c.readTimeout = 20000
            try {
                if (c.responseCode == 401) error(tr("Wrong password"))
                if (c.responseCode != 200) error(tr("Host answered %s", c.responseCode))
                return JSONObject(c.inputStream.bufferedReader().readText())
            } finally {
                c.disconnect()
            }
        }
        val info = get("/api/info")
        if (info.optString("app") != "plainsong") error(tr("This is not a Plainsong or Simple host"))
        val library = get("/api/library$key")
        val json = library.getJSONArray("tracks")
        val found = LinkedHashMap<String, Track>()
        val types = HashMap<String, String>()
        val where = HashMap<Long, String>()
        for (i in 0 until json.length()) {
            val t = json.getJSONObject(i)
            val id = t.getString("id")
            val url = "$base/api/track/${Uri.encode(id)}$key"
            // negative ids never collide with MediaStore ids
            found[id] = Track(-1L - i, t.optString("title", "?"), t.optString("artist"), t.optString("album"), Uri.parse(url),
                duration = (t.optDouble("duration", 0.0) * 1000).toLong())
            where[-1L - i] = t.optString("folder").trim('/')
            types[url] = t.optString("ext", "mp3").filter { it.isLetterOrDigit() }.take(5)
        }
        val lists = library.getJSONArray("playlists")
        playlists = (0 until lists.length()).associate { i ->
            val o = lists.getJSONObject(i)
            val ids = o.getJSONArray("ids")
            o.getString("name") to List(ids.length()) { found[ids.getString(it)] }.filterNotNull()
        }
        list = found.values.toList()
        tracks = list.associateBy { it.uri.toString() }
        ext = types
        folders = where
        host = base
        online = true
        name = info.optString("name", "Host")
    }

    /** true if the host still answers; blocks, so call it off the main thread */
    fun ping(): Boolean = runCatching {
        val c = URL("$host/api/info").openConnection() as HttpURLConnection
        c.connectTimeout = 3000
        c.readTimeout = 3000
        try { c.responseCode == 200 } finally { c.disconnect() }
    }.getOrDefault(false)

    fun disconnect() {
        name = ""; online = true; list = emptyList(); playlists = emptyMap()
        hostKind = "Albums"; hostOpened = null; hostDir = ""; hostScroll.clear()
    }

    fun download(c: Context, songs: List<Track>) {
        val used = HashMap<String, Int>()
        songs.forEach { t ->
            val base = "${t.artist} - ${t.title}".replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").take(80)
            val type = ext[t.uri.toString()] ?: "mp3"
            // two songs with the same artist and title must not end up in one file
            val n = used.merge("$base.$type".lowercase(), 1, Int::plus)!!
            DownloadService.pending += Wanted(t.uri.toString(), if (n == 1) "$base.$type" else "$base ($n).$type")
        }
        ContextCompat.startForegroundService(c, Intent(c, DownloadService::class.java))
    }
}

/** its own composable, so progress does not redraw the whole list */
@Composable
private fun Progress() {
    val context = LocalContext.current
    val total = DownloadService.total.intValue
    if (total == 0) return
    val at = DownloadService.done.intValue + DownloadService.failed.intValue
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Downloading %s of %s", at, total), Modifier.weight(1f))
        TextButton({ context.startService(Intent(context, DownloadService::class.java).setAction("cancel")) }) { Text(tr("Cancel")) }
    }
}

@Composable
fun NetworkPage(share: Boolean, query: String, tracks: List<Track>, playlists: Map<String, List<Long>>, play: (List<Track>, Int) -> Unit, queue: (List<Track>, Boolean) -> Unit, modifier: Modifier) {
    Column(modifier) {
        if (share) HostPage(tracks, playlists) else ClientPage(query, play, queue)
    }
}

@Composable
private fun ClientPage(query: String, play: (List<Track>, Int) -> Unit, queue: (List<Track>, Boolean) -> Unit) {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf(emptyList<Track>()) }
    // Android 8 and 9 need permission to write into Music
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) Remote.download(context, waiting) }
    fun download(songs: List<Track>) {
        if (Build.VERSION.SDK_INT >= 29 || context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == 0) Remote.download(context, songs)
        else { waiting = songs; ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    }
    if (Remote.name.isEmpty()) ConnectForm() else Library(query, play, queue, ::download)
}

@Composable
private fun ConnectForm() {
    val context = LocalContext.current
    val p = prefs(context)
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(p.getString("netHost", "")!!) }
    var password by remember { mutableStateOf(p.getString("netPass", "")!!) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.Wifi, null, Modifier.size(48.dp))
        Text(tr("Connect to a device"), fontSize = 20.sp)
        Text(tr("Open Share on the other device, then type the address it shows."), textAlign = TextAlign.Center,
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Host address (LAN or Tailscale)")) })
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true,
            visualTransformation = PasswordVisualTransformation(), label = { Text(tr("Password, if the host set one")) })
        if (problem.isNotEmpty()) Text(problem, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        Button({
            busy = true
            problem = ""
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { Remote.connect(address, password) } }
                    .onSuccess { p.edit().putString("netHost", address).putString("netPass", password).apply() }
                    .onFailure { problem = it.message ?: tr("Could not connect") }
                busy = false
            }
        }, Modifier.fillMaxWidth(), enabled = !busy && address.isNotBlank()) { Text(if (busy) tr("Connecting…") else tr("Connect")) }
    }
}

/** where the user is on the host; outside the composition, which is dropped while the player is full screen */
private var hostKind by mutableStateOf("Albums")
private var hostOpened by mutableStateOf<String?>(null)
private var hostDir by mutableStateOf("")
private val hostScroll = HashMap<String, LazyListState>()

/** the host as one card: its state, the way out, and the kinds of things to browse */
@Composable
private fun HostCard(place: String, count: Int, back: (() -> Unit)?, kinds: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(16.dp, 4.dp).clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant).padding(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (back != null) Btn(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back"), click = back)
            // filled while the host answers, an empty ring once it stops
            else Box(Modifier.padding(horizontal = 12.dp).size(8.dp).clip(CircleShape)
                .then(if (Remote.online) Modifier.background(colors.onSurface) else Modifier.border(1.dp, colors.onSurface, CircleShape)))
            Column(Modifier.weight(1f)) {
                Text(place, fontFamily = Serif, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (Remote.online) tr("%s tracks", count) else tr("Disconnected, retrying…"), fontSize = 12.sp,
                    color = if (Remote.online) colors.onSurfaceVariant else colors.error)
            }
            Btn(Icons.Outlined.LinkOff, tr("Disconnect")) { Remote.disconnect() }
        }
        if (kinds) Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).background(colors.background).padding(3.dp)) {
            listOf("Albums", "Folders", "Playlists", "Songs").forEach { k ->
                Text(tr(k), Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (hostKind == k) colors.onSurface else Color.Transparent)
                    .clickable { hostKind = k; hostDir = "" }.padding(2.dp, 8.dp),
                    color = if (hostKind == k) colors.surface else colors.onSurfaceVariant,
                    fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** the host's music, laid out like Home: kinds, bulk actions, rows with covers */
@Composable
private fun Library(query: String, play: (List<Track>, Int) -> Unit, queue: (List<Track>, Boolean) -> Unit, download: (List<Track>) -> Unit) {
    val albums = remember(Remote.list) { Remote.list.groupBy { it.album }.toSortedMap(String.CASE_INSENSITIVE_ORDER) }
    val groups: Map<String, List<Track>> = if (hostKind == "Playlists") Remote.playlists.filterValues { it.isNotEmpty() } else albums
    val inside = hostOpened?.let { groups[it] }
    // everything below the open folder, the folders right under it, and the songs lying in it
    val browsing = hostKind == "Folders" && inside == null
    val below = if (!browsing || hostDir.isEmpty()) Remote.list else Remote.list.filter { val f = Remote.folders[it.id].orEmpty(); f == hostDir || f.startsWith("$hostDir/") }
    val prefix = if (hostDir.isEmpty()) "" else "$hostDir/"
    val subfolders = if (!browsing || query.isNotBlank()) emptyList() else below.map { Remote.folders[it.id].orEmpty() }
        .filter { it != hostDir && it.isNotEmpty() }.map { prefix + it.removePrefix(prefix).substringBefore('/') }.distinct().sorted()
    val songs = remember(Remote.list, hostKind, hostOpened, query, hostDir) {
        (inside ?: if (browsing && query.isBlank()) below.filter { Remote.folders[it.id].orEmpty() == hostDir } else below).filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) }
    }
    val listing = inside == null && (hostKind == "Albums" || hostKind == "Playlists") && query.isBlank()
    val deep = inside != null || (browsing && hostDir.isNotEmpty())
    fun up() { if (inside != null) hostOpened = null else hostDir = hostDir.substringBeforeLast('/', "") }
    BackHandler(deep) { up() }

    val place = hostOpened ?: if (browsing && hostDir.isNotEmpty()) hostDir.substringAfterLast('/') else Remote.name
    HostCard(place, (inside ?: below).size, if (deep) ::up else null, inside == null)
    val target = if (listing) Remote.list else if (browsing && query.isBlank()) below else songs
    ActionBar(listOf(
        Action(Icons.Outlined.Shuffle, tr("Shuffle"), target.isNotEmpty()) { play(target.shuffled(), 0) },
        Action(Icons.Outlined.SkipNext, tr("Play next"), target.isNotEmpty()) { queue(target, true) },
        Action(Icons.Outlined.QueueMusic, tr("Add to queue"), target.isNotEmpty()) { queue(target, false) },
        Action(Icons.Outlined.Download, tr("Download"), target.isNotEmpty()) { download(target) }))
    Progress()
    LazyColumn(state = hostScroll.getOrPut("$hostKind|$hostOpened|$hostDir") { LazyListState() }) {
        if (listing) items(groups.keys.toList()) { name ->
            val inGroup = groups.getValue(name)
            ArtLine(inGroup, name, "$name\n${tr("%s tracks", inGroup.size)}") { hostOpened = name }
        }
        else items(subfolders) { f ->
            val count = below.count { val at = Remote.folders[it.id].orEmpty(); at == f || at.startsWith("$f/") }
            ArtLine(below.filter { val at = Remote.folders[it.id].orEmpty(); at == f || at.startsWith("$f/") }, f.substringAfterLast('/'), "${f.substringAfterLast('/')} ($count)") { hostDir = f }
        }
        if (!listing) itemsIndexed(songs) { i, t ->
            Line(t, t.title, t.artist, actions = { Btn(Icons.Outlined.Download, tr("Download")) { download(listOf(t)) } }) { play(songs, i) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostPage(tracks: List<Track>, playlists: Map<String, List<Long>>) {
    val context = LocalContext.current
    var password by remember { mutableStateOf(prefs(context).getString("sharePass", "")!!) }
    var all by remember { mutableStateOf(true) }
    var lists by remember { mutableStateOf(emptySet<String>()) }
    var albums by remember { mutableStateOf(emptySet<String>()) }
    var songs by remember { mutableStateOf(emptySet<Long>()) }
    var folders by remember { mutableStateOf(emptySet<String>()) }
    var query by remember { mutableStateOf("") }
    // which kinds of things are listed; what is ticked stays chosen while its kind is hidden
    var shown by remember { mutableStateOf(prefs(context).getStringSet("shareShow", setOf("Playlists", "Folders"))!!.toSet()) }
    // every folder that holds songs, directly or further down
    val byFolder = remember(tracks) {
        val out = sortedMapOf<String, MutableList<Track>>()
        tracks.forEach { t ->
            var dir = t.path.substring(0, t.path.lastIndexOf('/') + 1)
            while (dir.isNotEmpty() && !dir.endsWith(":")) {
                out.getOrPut(dir) { mutableListOf() }.add(t)
                dir = parentOf(dir)
            }
        }
        out
    }
    val byAlbum = remember(tracks) { tracks.groupBy { it.album } }
    val byId = remember(tracks) { tracks.associateBy { it.id } }
    val small = Modifier.size(40.dp)
    fun <T> Set<T>.flip(x: T) = if (x in this) this - x else this + x
    val chosen = if (all) tracks else {
        val ids = songs + lists.flatMap { playlists[it].orEmpty() } + folders.flatMap { byFolder[it].orEmpty() }.map { it.id }
        tracks.filter { it.id in ids || it.album in albums }
    }
    val running = ShareService.running.value
    LazyColumn {
        item {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                if (running) {
                    Text(tr("Connect to one of these:"))
                    ShareService.addresses().forEach { Text(it, fontSize = 20.sp) }
                    Button({ context.stopService(Intent(context, ShareService::class.java)) }) { Text(tr("Stop sharing")) }
                } else {
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Password (empty = open to everyone)")) })
                    Button({
                        prefs(context).edit().putString("sharePass", password).apply()
                        ShareService.pending = ShareService.Job(chosen, if (all) playlists else playlists.filterKeys { it in lists }, password)
                        ContextCompat.startForegroundService(context, Intent(context, ShareService::class.java))
                    }, enabled = chosen.isNotEmpty()) { Text(tr("Share %s tracks", chosen.size)) }
                }
            }
        }
        if (!running) {
            item { Choice(tr("Whole library"), all, { all = !all }) }
            if (!all) {
                item {
                    FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                        listOf("Playlists", "Albums", "Folders", "Songs").forEach { kind ->
                            FilterChip(kind in shown, {
                                shown = shown.flip(kind)
                                prefs(context).edit().putStringSet("shareShow", shown).apply()
                            }, { Text(tr(kind)) })
                        }
                    }
                }
                item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), singleLine = true, placeholder = { Text(tr("Find by name")) }) }
                if ("Playlists" in shown) items(playlists.keys.filter { it.contains(query, true) }) { Choice(tr("Playlist: %s", it), it in lists, { lists = lists.flip(it) }) { PlaylistArt(playlists[it].orEmpty().mapNotNull { id -> byId[id] }, it, small) } }
                if ("Folders" in shown) items(byFolder.keys.filter { it.substringAfter(':').contains(query, true) }) {
                    val name = it.substringAfter(':').trimEnd('/')
                    Choice(tr("Folder: %s", "$name (${byFolder[it]!!.size})"), it in folders, { folders = folders.flip(it) }) { Art(byFolder[it]!!, name.substringAfterLast('/'), small) }
                }
                if ("Albums" in shown) items(byAlbum.keys.filter { it.contains(query, true) }) { Choice(tr("Album: %s", it), it in albums, { albums = albums.flip(it) }) { Art(byAlbum[it].orEmpty(), it, small) } }
                if ("Songs" in shown) items(tracks.filter { it.title.contains(query, true) }, key = { it.id }) { Choice(it.title, it.id in songs, { songs = songs.flip(it.id) }) { Cover(it, small) } }
            }
        }
    }
}

@Composable
private fun Choice(name: String, on: Boolean, flip: () -> Unit, art: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clickable(onClick = flip).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, { flip() })
        art()
        Text(name, Modifier.padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
