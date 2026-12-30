package com.simple.player

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.core.content.ContextCompat
import android.widget.Toast
import android.provider.MediaStore
import android.util.Size
import androidx.activity.ComponentActivity
import android.content.Intent
import android.media.audiofx.AudioEffect
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

fun prefs(c: Context) = c.getSharedPreferences("s", Context.MODE_PRIVATE)

private val covers = android.util.LruCache<Long, ImageBitmap>(80)
fun forgetCover(id: Long) { covers.remove(id) }
private const val FAVORITES = "\u0000favorites"

data class Track(val id: Long, val title: String, val artist: String, val album: String, val uri: Uri, val path: String = "", val duration: Long = 0, val added: Long = 0)

private val Serif = FontFamily(Font(R.font.serif))
private val Sans = FontFamily(Font(R.font.sans), Font(R.font.sans_medium, FontWeight.Medium))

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

fun Track.item() = MediaItem.Builder().setMediaId(id.toString()).setUri(uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build()).build()

class MainActivity : ComponentActivity() {
    private var player by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Diag.init(this)
        applyLanguage(this)
        Diag.log("start ${packageManager.getPackageInfo(packageName, 0).versionName} sdk ${Build.VERSION.SDK_INT}")
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        future.addListener({ if (!future.isCancelled) player = future.get() }, ContextCompat.getMainExecutor(this))
        setContent {
            var theme by remember { mutableStateOf(prefs(this).getString("theme", "system")!!) }
            val dark = if (theme == "system") isSystemInDarkTheme() else theme == "dark"
            val colors = mono(dark)
            MaterialTheme(colors) {
                Surface(Modifier.fillMaxSize(), color = colors.background) {
                    CompositionLocalProvider(LocalLayoutDirection provides if (Lang.persian) LayoutDirection.Rtl else LayoutDirection.Ltr, LocalTextStyle provides TextStyle(fontFamily = Sans, fontSize = 15.sp)) {
                        App(player, theme) { theme = it; prefs(this).edit().putString("theme", it).apply() }
                        Editors.lyrics?.let { t -> player?.let { p -> LrcEditor(t, p) { Editors.lyrics = null } } }
                        Editors.tags?.let { TagEditor(it, player) { Editors.tags = null } }
                        SaveStatus()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        player?.release()
        super.onDestroy()
    }
}

@Composable
fun App(player: MediaController?, theme: String, onTheme: (String) -> Unit) {
    val context = LocalContext.current
    var anim by remember { mutableStateOf(prefs(context).getBoolean("anim", true)) }
    val spin = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(context.checkSelfPermission(permission) == 0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var reload by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    // refresh and saved edits query again; a plain start trusts an unchanged cache
    val asked = remember { intArrayOf(0, TagJob.version) }
    LaunchedEffect(granted, reload, TagJob.version) {
        if (!granted) return@LaunchedEffect
        if (tracks.isEmpty()) tracks = withContext(Dispatchers.IO) { cachedTracks(context) }
        val force = asked[0] != reload || asked[1] != TagJob.version
        tracks = withContext(Dispatchers.IO) { library(context, force) }
        asked[0] = reload
        asked[1] = TagJob.version
    }

    var tab by remember { mutableIntStateOf(0) }
    var album by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var full by remember { mutableStateOf(false) }
    var lyrics by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(prefs(context).getString("sort", "Default")!!) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(player, full) { while (full) { tick++; delay(500) } }
    DisposableEffect(player) {
        val listener = object : Player.Listener { override fun onEvents(p: Player, events: Player.Events) { tick++ }
            override fun onPlaybackStateChanged(playbackState: Int) = Diag.log("state $playbackState")
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = Diag.log("playWhenReady $playWhenReady reason $reason")
            override fun onPlayerError(error: PlaybackException) { Diag.log("error ${error.errorCodeName} ${error.message}"); Toast.makeText(context, error.errorCodeName, Toast.LENGTH_LONG).show() }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    var favorites by remember { mutableStateOf(prefs(context).getStringSet("fav", emptySet())!!.toSet()) }
    DisposableEffect(Unit) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "fav") favorites = p.getStringSet("fav", emptySet())!!.toSet()
        }
        prefs(context).registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs(context).unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var homeSort by remember { mutableStateOf(prefs(context).getString("homeSort", "Default")!!) }
    fun favorite(id: Long) {
        favorites = if ("$id" in favorites) favorites - "$id" else favorites + "$id"
        prefs(context).edit().putStringSet("fav", favorites).apply()
    }
    // tap handlers read this state, so a row remembered from an earlier frame never holds a stale (null) player
    val live by rememberUpdatedState(player)
    fun enqueue(t: Track) = live?.run {
        addMediaItem(t.item())
        if (mediaItemCount == 1) prepare()
        Toast.makeText(context, tr("Added to queue"), Toast.LENGTH_SHORT).show()
    }
    tick.let {}
    val fade = key(tab, album) { remember { Animatable(if (anim) 0f else 1f) } }
    LaunchedEffect(fade) { fade.animateTo(1f, tween(220)) }
    val byId = remember(tracks) { tracks.associateBy { it.id.toString() } }
    val current = byId[player?.currentMediaItem?.mediaId ?: ""]

    fun play(list: List<Track>, index: Int) {
        Diag.log("tap ${list.getOrNull(index)?.id} index $index of ${list.size}, player ${live?.let { "state ${it.playbackState} connected ${it.isConnected}" } ?: "not ready"}")
        val p = live ?: return Toast.makeText(context, tr("Player is still starting, tap again"), Toast.LENGTH_SHORT).show()
        p.setMediaItems(list.map { it.item() }, index, 0)
        p.prepare()
        p.play()
    }

    // with a chosen music folder, Home lists it as it is on disk; album then holds a folder prefix
    val folder = remember(reload) { prefs(context).getString("folder", "")!! }
    var view by remember { mutableStateOf(prefs(context).getString("view", "Albums")!!) }
    val root = if (folder.isEmpty()) (if (view == "Folders") "primary:" else "") else if (folder.endsWith(":")) folder else "$folder/"
    var opened by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<List<Track>?>(null) }
    picking?.let { t -> PlaylistPicker(t) { picking = null } }
    fun playNext(t: Track) = live?.run {
        addMediaItem(if (mediaItemCount == 0) 0 else currentMediaItemIndex + 1, t.item())
        if (mediaItemCount == 1) prepare()
    }
    fun up() { album = if (root.isEmpty()) null else album?.dropLast(1)?.let { it.take(maxOf(it.lastIndexOf('/'), it.indexOf(':')) + 1) }?.takeIf { it != root } }

    BackHandler(full || album != null || tab != 0) { if (full) full = false else if (album != null) up() else if (tab == 3 && opened != null) opened = null else tab = 0 }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        AnimatedContent(full, Modifier.weight(1f), label = "player", transitionSpec = {
            if (!anim) EnterTransition.None togetherWith ExitTransition.None
            else if (targetState) slideInVertically(tween(300)) { it } togetherWith fadeOut(tween(300))
            else (fadeIn(tween(300)) togetherWith slideOutVertically(tween(300)) { it }).apply { targetContentZIndex = -1f }
        }) { isFull -> Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        tick.let {}
        if (isFull && current != null && player != null) {
            PlayerScreen(current, player, player.currentPosition, player.duration, player.isPlaying, player.shuffleModeEnabled, player.repeatMode,
                "${current.id}" in favorites, lyrics, { favorite(current.id) }, { lyrics = !lyrics }, { picking = listOf(current) },
                { tick++ }, { full = false }, Modifier.weight(1f).fillMaxWidth())
        } else {
            Row(Modifier.padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(tr("Search tracks and albums")) })
                IconButton({ reload++; scope.launch { spin.snapTo(0f); spin.animateTo(360f, tween(700)) } }) {
                    Icon(Icons.Outlined.Refresh, tr("Refresh"), Modifier.rotate(spin.value))
                }
            }
            val shown = remember(tracks, query, tab, album, sort, root, favorites) { when {
                query.isNotBlank() -> tracks.filter { it.title.contains(query, true) || it.album.contains(query, true) }
                tab == 1 -> emptyList()
                album == FAVORITES -> tracks.filter { "${it.id}" in favorites }
                root.isNotEmpty() && tab == 0 -> (album ?: root).let { at -> tracks.filter { it.path.startsWith(at) && '/' !in it.path.removePrefix(at) } }
                album != null -> tracks.filter { it.album == album }
                else -> emptyList()
            }.let { list ->
                if (tab == 1 && query.isBlank()) list else when (sort) {
                    "Title" -> list.sortedBy { it.title.lowercase() }
                    "Artist" -> list.sortedBy { it.artist.lowercase() }
                    "Newest" -> list.sortedByDescending { it.added }
                    "Longest" -> list.sortedByDescending { it.duration }
                    else -> list
                }
            }
            }
            val title = if (query.isNotBlank()) tr("Search") else if (tab == 1) tr("Queue") else if (tab == 2) tr("Settings") else if (tab == 3) tr("Playlists") else if (album == FAVORITES) tr("Favorites") else if (root.isNotEmpty()) album?.dropLast(1)?.substringAfterLast('/')?.substringAfterLast(':') ?: tr("Home") else album ?: tr("Home")
            Row(Modifier.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontFamily = Serif, fontSize = 38.sp, lineHeight = 42.sp)
                if (album != null && tab == 0 && query.isBlank()) Btn(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back")) { up() }
            }
            if (folder.isEmpty() && tab == 0 && album == null && query.isBlank()) {
                Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    listOf("Albums", "Folders").forEach { name ->
                        FilterChip(view == name, { view = name; prefs(context).edit().putString("view", name).apply() }, { Text(tr(name)) })
                    }
                }
            }
            if ((album != null && tab == 0) || query.isNotBlank()) {
                val bulk = if (query.isBlank() && root.isNotEmpty() && album != FAVORITES) tracks.filter { it.path.startsWith(album ?: root) } else shown
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    Button({ player?.shuffleModeEnabled = false; play(bulk.shuffled(), 0) }, enabled = bulk.isNotEmpty()) { Text(tr("Shuffle")) }
                    OutlinedButton({
                        player?.run { addMediaItems(if (mediaItemCount == 0) 0 else currentMediaItemIndex + 1, bulk.map { it.item() }); prepare() }
                        Toast.makeText(context, tr("Playing next"), Toast.LENGTH_SHORT).show()
                    }, enabled = bulk.isNotEmpty()) { Text(tr("Play next")) }
                    OutlinedButton({
                        player?.run { addMediaItems(bulk.map { it.item() }); prepare() }
                        Toast.makeText(context, tr("Added to queue"), Toast.LENGTH_SHORT).show()
                    }, enabled = bulk.isNotEmpty()) { Text(tr("Add to queue")) }
                    if (query.isBlank()) OutlinedButton({ Editors.tags = bulk }, enabled = bulk.isNotEmpty()) { Text(tr("Edit tags")) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    listOf("Default", "Title", "Artist", "Newest", "Longest").forEach { name ->
                        FilterChip(sort == name, { sort = name; prefs(context).edit().putString("sort", name).apply() }, { Text(tr(name)) })
                    }
                }
            }
            if (root.isEmpty() && tab == 0 && album == null && query.isBlank() && granted) {
                Button({ player?.shuffleModeEnabled = false; play(tracks.shuffled(), 0) }, Modifier.padding(horizontal = 16.dp), enabled = tracks.isNotEmpty()) { Text(tr("Shuffle all")) }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    listOf("Default", "Title", "Artist", "Newest", "Longest").forEach { name ->
                        FilterChip(homeSort == name, { homeSort = name; prefs(context).edit().putString("homeSort", name).apply() }, { Text(tr(name)) })
                    }
                }
            }
            val albums = remember(tracks, homeSort) { tracks.groupBy { it.album }.toList().let { all ->
                        when (homeSort) {
                            "Title" -> all.sortedBy { it.first.lowercase() }
                            "Artist" -> all.sortedBy { it.second[0].artist.lowercase() }
                            "Newest" -> all.sortedByDescending { a -> a.second.maxOf { it.added } }
                            "Longest" -> all.sortedByDescending { a -> a.second.sumOf { it.duration } }
                            else -> all
                        }
                    } }
            if (tab == 1 && query.isBlank() && player != null) Column(Modifier.weight(1f).alpha(fade.value)) {
                QueueBar(player, tracks)
                QueueList(player, tracks, current, Modifier.weight(1f))
            }
            else if (tab == 0 && root.isNotEmpty() && query.isBlank() && granted) FolderPage(tracks, root, full, sort,
                { sort = it; prefs(context).edit().putString("sort", it).apply() }, player, { list, i -> play(list, i) },
                { t -> FolderActions(t, "${t.id}" in favorites, { favorite(t.id) }, { playNext(t) }, { enqueue(t) }, { picking = listOf(t) }) },
                current, { picking = it }, Modifier.weight(1f))
            else if (tab == 3 && query.isBlank()) PlaylistsPage(tracks, favorites, opened, { opened = it }, { list, i -> play(list, i) }, Modifier.weight(1f).alpha(fade.value))
            else {
            val listState = rememberLazyListState()
            val home = root.isEmpty() && tab == 0 && album == null && query.isBlank()
            FastScroll(listState, Modifier.weight(1f).alpha(fade.value), { i ->
                val order = if (home) homeSort else sort
                if (order == "Newest" || order == "Longest" || tab == 2) null
                else if (home) albums.getOrNull(i - if (favorites.isNotEmpty()) 1 else 0)?.let { initial(if (order == "Artist") it.second[0].artist else it.first) }
                else shown.getOrNull(i)?.let { initial(if (order == "Artist") it.artist else if (order == "Title") it.title else it.album) }
            }) {
            LazyColumn(Modifier.fillMaxSize(), listState) {
                if (!granted) item { Button({ ask.launch(permission) }, Modifier.padding(16.dp)) { Text(tr("Allow access to music")) } }
                else if (tab == 2 && query.isBlank()) item { Settings(player, tracks.size, theme, onTheme, anim, { anim = it }, { reload++ }) }
                else if (root.isEmpty() && tab == 0 && album == null && query.isBlank()) {
                    if (favorites.isNotEmpty()) item {
                        Row(Modifier.fillMaxWidth().clickable { album = FAVORITES }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Favorite, null)
                            Text(tr("Favorites"), Modifier.padding(start = 16.dp))
                        }
                    }
                    itemsIndexed(albums) { _, (name, list) -> Line(list[0], name, tr("%s tracks", list.size)) { album = name } }
                } else {
                    if (root.isNotEmpty() && tab == 0 && query.isBlank() && album != FAVORITES) {
                        val at = album ?: root
                        if (album == null && favorites.isNotEmpty()) item { FolderLine(tr("Favorites"), Icons.Filled.Favorite) { album = FAVORITES } }
                        val folders = tracks.filter { it.path.startsWith(at) && '/' in it.path.removePrefix(at) }
                            .groupBy { it.path.removePrefix(at).substringBefore('/') }.toList().let { all ->
                                when (sort) {
                                    "Newest" -> all.sortedByDescending { f -> f.second.maxOf { it.added } }
                                    "Longest" -> all.sortedByDescending { f -> f.second.sumOf { it.duration } }
                                    else -> all.sortedBy { it.first.lowercase() }
                                }
                            }
                        itemsIndexed(folders) { _, (name, list) -> FolderLine("$name (${list.size})", Icons.Outlined.Folder) { album = "$at$name/" } }
                    }
                    itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                    Line(t, t.title, t.artist, t.id == current?.id, {
                        Btn(if ("${t.id}" in favorites) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, tr("Favorite")) { favorite(t.id) }
                        TrackMenu(t, { playNext(t) }, { enqueue(t) }, { picking = listOf(t) })
                    }) { play(shown, i) }
                }
                }
            }
            }
            }
            if (current != null && player != null) {
                HorizontalDivider()
                Row(Modifier.clickable { full = true }.padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(current, Modifier.size(40.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(current.artist, maxLines = 1, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Btn(Icons.Outlined.SkipPrevious, tr("Previous")) { player.seekToPrevious() }
                    Btn(if (player.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, tr("Play or pause")) { if (player.isPlaying) player.pause() else player.play() }
                    Btn(Icons.Outlined.SkipNext, tr("Next")) { player.seekToNext() }
                }
            }
        }
        } }
        if (!(full && current != null)) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceAround) {
            listOf(0 to Icons.Outlined.Home, 3 to Icons.Outlined.LibraryMusic, 1 to Icons.Outlined.QueueMusic, 2 to Icons.Outlined.Tune).forEach { (i, icon) ->
                Btn(icon, listOf(tr("Home"), tr("Queue"), tr("Settings"), tr("Playlists"))[i], tab == i) { tab = i; album = null; opened = null; full = false; query = "" }
            }
        }
        }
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

private fun mono(dark: Boolean): ColorScheme {
    val bg = Color(if (dark) 0xFF14140F else 0xFFF5F2EA)
    val soft = Color(if (dark) 0xFF1C1C17 else 0xFFEFEBE1)
    val ink = Color(if (dark) 0xFFF0EDE4 else 0xFF1A1A17)
    val dim = Color(if (dark) 0xFF77746A else 0xFF8A877D)
    val line = Color(if (dark) 0xFF2C2C25 else 0xFFDCD8CC)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = ink, onPrimary = bg, primaryContainer = ink, onPrimaryContainer = bg,
        secondary = ink, onSecondary = bg, secondaryContainer = line, onSecondaryContainer = ink,
        tertiary = ink, onTertiary = bg, tertiaryContainer = line, onTertiaryContainer = ink,
        background = bg, onBackground = ink, surface = bg, onSurface = ink,
        surfaceVariant = soft, onSurfaceVariant = dim, surfaceTint = bg, outline = dim, outlineVariant = line,
        surfaceContainerLowest = bg, surfaceContainerLow = soft, surfaceContainer = soft,
        surfaceContainerHigh = soft, surfaceContainerHighest = line, inversePrimary = bg)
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
