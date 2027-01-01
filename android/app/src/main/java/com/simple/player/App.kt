package com.simple.player

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext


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
    var share by remember { mutableStateOf(ShareService.running.value) }
    val hostSearch = tab == 4 && !share && Remote.name.isNotEmpty()
    val find = if (hostSearch) "" else query
    // what was typed for a host must not turn into a phone search when it goes away
    LaunchedEffect(Remote.name) { if (tab == 4 && Remote.name.isEmpty()) query = "" }
    // ask the host every few seconds; two misses in a row, so one slow answer is not called a disconnect
    LaunchedEffect(Remote.name) {
        var misses = 0
        while (Remote.name.isNotEmpty()) {
            delay(5000)
            val answered = withContext(Dispatchers.IO) { Remote.ping() }
            if (Remote.name.isEmpty()) break
            misses = if (answered) 0 else misses + 1
            if (Remote.online != misses < 2) {
                Remote.online = misses < 2
                Toast.makeText(context, if (Remote.online) tr("Connected again") else tr("Disconnected from the host"), Toast.LENGTH_LONG).show()
            }
        }
    }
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
        if (id < 0) return // a connected host's track, gone after disconnect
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
    val current = player?.currentMediaItem?.let { item -> item.mediaId.let { id -> byId[id] ?: Remote.tracks[id] ?: if (isRemote(id)) remoteTrack(item) else null } }

    fun play(list: List<Track>, index: Int) {
        Diag.log("tap ${list.getOrNull(index)?.id} index $index of ${list.size}, player ${live?.let { "state ${it.playbackState} connected ${it.isConnected}" } ?: "not ready"}")
        val p = live ?: return Toast.makeText(context, tr("Player is still starting, tap again"), Toast.LENGTH_SHORT).show()
        // with shuffle on, a new queue starts at the chosen song and the rest is mixed
        val mix = p.shuffleModeEnabled && index in list.indices
        val order = if (mix) listOf(list[index]) + list.filterIndexed { i, _ -> i != index }.shuffled() else list
        p.setMediaItems(order.map { it.item() }, if (mix) 0 else index, 0)
        p.prepare()
        p.play()
    }

    // with a chosen music folder, Home lists it as it is on disk; album then holds a folder prefix
    val folder = remember(reload) { prefs(context).getString("folder", "")!! }
    var view by remember { mutableStateOf(prefs(context).getString("view", "Albums")!!) }
    val root = if (folder.isEmpty()) (if (view == "Folders") "primary:" else "") else if (folder.endsWith(":")) folder else "$folder/"
    var opened by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<List<Track>?>(null) }
    picking?.let { t -> PlaylistPicker(t, tracks) { picking = null } }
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
                "${current.id}" in favorites, lyrics, { favorite(current.id) }, { lyrics = !lyrics }, { if (current.id >= 0) picking = listOf(current) },
                { tick++ }, { full = false }, Modifier.weight(1f).fillMaxWidth())
        } else {
            val shown = remember(tracks, find, tab, album, sort, root, favorites) { when {
                find.isNotBlank() -> tracks.filter { it.title.contains(find, true) || it.album.contains(find, true) }
                tab == 1 -> emptyList()
                root.isNotEmpty() && tab == 0 -> (album ?: root).let { at -> tracks.filter { it.path.startsWith(at) && '/' !in it.path.removePrefix(at) } }
                album != null -> tracks.filter { it.album == album }
                else -> emptyList()
            }.let { list ->
                if (tab == 1 && find.isBlank()) list else when (sort) {
                    "Title" -> list.sortedBy { it.title.lowercase() }
                    "Artist" -> list.sortedBy { it.artist.lowercase() }
                    "Newest" -> list.sortedByDescending { it.added }
                    "Longest" -> list.sortedByDescending { it.duration }
                    else -> list
                }
            }
            }
            val title = if (find.isNotBlank()) tr("Search") else if (tab == 1) tr("Queue") else if (tab == 2) tr("Settings") else if (tab == 3) tr("Playlists") else if (tab == 4) tr("Network") else if (root.isNotEmpty()) album?.dropLast(1)?.substringAfterLast('/')?.substringAfterLast(':') ?: tr("Home") else album ?: tr("Home")
            val network = tab == 4 && find.isBlank()
            val settings = tab == 2 && find.isBlank()
            Row(Modifier.padding(start = 16.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (settings) Spacer(Modifier.width(48.dp)) // keeps the title in the middle
                Text(title, if (network) Modifier else Modifier.weight(1f), fontFamily = Serif, fontSize = 38.sp, lineHeight = 42.sp,
                    textAlign = if (settings) TextAlign.Center else TextAlign.Start)
                if (network) Row(Modifier.weight(1f).padding(start = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    FilterChip(!share, { share = false; query = "" }, { Text(tr("Connected"), maxLines = 1) })
                    FilterChip(share, { share = true; query = "" }, { Text(tr("Share") + if (ShareService.running.value) " •" else "", maxLines = 1) })
                }
                if (album != null && tab == 0 && find.isBlank()) Btn(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back")) { up() }
                IconButton({ reload++; scope.launch { spin.snapTo(0f); spin.animateTo(360f, tween(700)) } }) {
                    Icon(Icons.Outlined.Refresh, tr("Refresh"), Modifier.rotate(spin.value))
                }
            }
            val homeList = root.isEmpty() && tab == 0 && album == null && find.isBlank()
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), singleLine = true,
                placeholder = { Text(tr(if (hostSearch) "Search this host" else "Search tracks and albums")) },
                trailingIcon = if (tab != 0 && find.isBlank()) null else ({
                    SortButton(if (homeList) homeSort else sort) {
                        if (homeList) homeSort = it else sort = it
                        prefs(context).edit().putString(if (homeList) "homeSort" else "sort", it).apply()
                    }
                }))
            if (folder.isEmpty() && tab == 0 && album == null && find.isBlank()) {
                Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    listOf("Albums", "Folders").forEach { name ->
                        FilterChip(view == name, { view = name; prefs(context).edit().putString("view", name).apply() }, { Text(tr(name)) })
                    }
                }
            }
            if ((album != null && tab == 0) || find.isNotBlank()) {
                val bulk = if (find.isBlank() && root.isNotEmpty()) tracks.filter { it.path.startsWith(album ?: root) } else shown
                ActionBar(listOfNotNull(
                    Action(Icons.Outlined.Shuffle, tr("Shuffle"), bulk.isNotEmpty()) { player?.shuffleModeEnabled = false; play(bulk.shuffled(), 0) },
                    Action(Icons.Outlined.SkipNext, tr("Play next"), bulk.isNotEmpty()) {
                        player?.run { addMediaItems(if (mediaItemCount == 0) 0 else currentMediaItemIndex + 1, bulk.map { it.item() }); prepare() }
                        Toast.makeText(context, tr("Playing next"), Toast.LENGTH_SHORT).show()
                    },
                    Action(Icons.Outlined.QueueMusic, tr("Add to queue"), bulk.isNotEmpty()) {
                        player?.run { addMediaItems(bulk.map { it.item() }); prepare() }
                        Toast.makeText(context, tr("Added to queue"), Toast.LENGTH_SHORT).show()
                    },
                    if (find.isBlank()) Action(Icons.Outlined.Edit, tr("Edit tags"), bulk.isNotEmpty()) { Editors.tags = bulk } else null))
            }
            if (root.isEmpty() && tab == 0 && album == null && find.isBlank() && granted) {
                ActionBar(listOf(
                    Action(Icons.Outlined.Shuffle, tr("Shuffle"), tracks.isNotEmpty()) { player?.shuffleModeEnabled = false; play(tracks.shuffled(), 0) },
                    Action(Icons.Outlined.SkipNext, tr("Play next"), tracks.isNotEmpty()) {
                        player?.run { addMediaItems(if (mediaItemCount == 0) 0 else currentMediaItemIndex + 1, tracks.map { it.item() }); prepare() }
                        Toast.makeText(context, tr("Playing next"), Toast.LENGTH_SHORT).show()
                    },
                    Action(Icons.Outlined.QueueMusic, tr("Add to queue"), tracks.isNotEmpty()) {
                        player?.run { addMediaItems(tracks.map { it.item() }); prepare() }
                        Toast.makeText(context, tr("Added to queue"), Toast.LENGTH_SHORT).show()
                    },
                    Action(Icons.Outlined.PlaylistAdd, tr("Add to playlist"), tracks.isNotEmpty()) { picking = tracks },
                    Action(Icons.Outlined.Edit, tr("Edit tags"), tracks.isNotEmpty()) { Editors.tags = tracks }))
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
            if (tab == 1 && find.isBlank() && player != null) Column(Modifier.weight(1f).alpha(fade.value)) {
                QueueBar(player, tracks)
                QueueList(player, tracks + Remote.list, current, Modifier.weight(1f))
            }
            else if (tab == 0 && root.isNotEmpty() && find.isBlank() && granted) FolderPage(tracks, root, full, sort, player, { list, i -> play(list, i) },
                { t -> FolderActions(t, "${t.id}" in favorites, { favorite(t.id) }, { playNext(t) }, { enqueue(t) }, { picking = listOf(t) }) },
                current, { picking = it }, Modifier.weight(1f))
            else if (tab == 4 && find.isBlank()) NetworkPage(share, query, tracks, decodePlaylists(prefs(context).getString("playlists", "{}")!!) + ("Liked songs" to favorites.mapNotNull { it.toLongOrNull() }),
                { list, i -> play(list, i) }, { list, next ->
                    player?.run { addMediaItems(if (next && mediaItemCount > 0) currentMediaItemIndex + 1 else mediaItemCount, list.map { it.item() }); prepare() }
                    Toast.makeText(context, if (next) tr("Playing next") else tr("Added to queue"), Toast.LENGTH_SHORT).show()
                }, Modifier.weight(1f).alpha(fade.value))
            else if (tab == 3 && find.isBlank()) PlaylistsPage(tracks, favorites, opened, { opened = it }, { list, i -> play(list, i) }, Modifier.weight(1f).alpha(fade.value))
            else {
            val listState = rememberLazyListState()
            val home = root.isEmpty() && tab == 0 && album == null && find.isBlank()
            FastScroll(listState, Modifier.weight(1f).alpha(fade.value), { i ->
                val order = if (home) homeSort else sort
                if (order == "Newest" || order == "Longest" || tab == 2) null
                else if (home) albums.getOrNull(i)?.let { initial(if (order == "Artist") it.second[0].artist else it.first) }
                else shown.getOrNull(i)?.let { initial(if (order == "Artist") it.artist else if (order == "Title") it.title else it.album) }
            }) {
            LazyColumn(Modifier.fillMaxSize(), listState) {
                if (!granted) item { Button({ ask.launch(permission) }, Modifier.padding(16.dp)) { Text(tr("Allow access to music")) } }
                else if (tab == 2 && find.isBlank()) item { Settings(player, tracks.size, theme, onTheme, anim, { anim = it }, { reload++ }) }
                else if (root.isEmpty() && tab == 0 && album == null && find.isBlank()) {
                    itemsIndexed(albums) { _, (name, list) -> ArtLine(list, name, "$name\n${tr("%s tracks", list.size)}") { album = name } }
                } else {
                    if (root.isNotEmpty() && tab == 0 && find.isBlank()) {
                        val at = album ?: root
                        val folders = tracks.filter { it.path.startsWith(at) && '/' in it.path.removePrefix(at) }
                            .groupBy { it.path.removePrefix(at).substringBefore('/') }.toList().let { all ->
                                when (sort) {
                                    "Newest" -> all.sortedByDescending { f -> f.second.maxOf { it.added } }
                                    "Longest" -> all.sortedByDescending { f -> f.second.sumOf { it.duration } }
                                    else -> all.sortedBy { it.first.lowercase() }
                                }
                            }
                        itemsIndexed(folders) { _, (name, list) -> ArtLine(list, name, "$name (${list.size})") { album = "$at$name/" } }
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
                    Column {
                        Cover(current, Modifier.size(40.dp))
                        PlayProgress(player, Modifier.padding(top = 3.dp).width(40.dp).height(3.dp))
                    }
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
            listOf(0 to Icons.Outlined.Home, 3 to Icons.Outlined.LibraryMusic, 1 to Icons.Outlined.QueueMusic, 4 to Icons.Outlined.Wifi, 2 to Icons.Outlined.Tune).forEach { (i, icon) ->
                Btn(icon, listOf(tr("Home"), tr("Queue"), tr("Settings"), tr("Playlists"), tr("Network"))[i], tab == i) { tab = i; album = null; opened = null; full = false; query = "" }
            }
        }
        }
    }
}
