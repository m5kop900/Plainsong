package com.simple.player

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

fun prefs(c: Context) = c.getSharedPreferences("s", Context.MODE_PRIVATE)

data class Track(val id: Long, val title: String, val artist: String, val album: String, val uri: Uri)

private val Serif = FontFamily(Font(R.font.serif))
private val Sans = FontFamily(Font(R.font.sans), Font(R.font.sans_medium, FontWeight.Medium))

fun loadTracks(c: Context): List<Track> {
    val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val cols = arrayOf("_id", "title", "artist", "album")
    val out = mutableListOf<Track>()
    c.contentResolver.query(base, cols, "is_music != 0" + if (prefs(c).getBoolean("hideShort", false)) " AND duration >= 30000" else "", null, "album, track, title")?.use {
        while (it.moveToNext()) {
            val id = it.getLong(0)
            out += Track(id, it.getString(1) ?: "?", it.getString(2) ?: "Unknown artist", it.getString(3) ?: "Unknown album", ContentUris.withAppendedId(base, id))
        }
    }
    return out
}

private fun Track.item() = MediaItem.Builder().setMediaId(id.toString()).setUri(uri)
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build()).build()

class MainActivity : ComponentActivity() {
    private var player by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        future.addListener({ if (!future.isCancelled) player = future.get() }, mainExecutor)
        setContent {
            var theme by remember { mutableStateOf(prefs(this).getString("theme", "system")!!) }
            val dark = if (theme == "system") isSystemInDarkTheme() else theme == "dark"
            val colors = if (dark) darkColorScheme(
                primary = Color(0xFFF0EDE4), onPrimary = Color(0xFF14140F), background = Color(0xFF14140F), onBackground = Color(0xFFF0EDE4),
                surface = Color(0xFF1C1C17), onSurface = Color(0xFFF0EDE4), onSurfaceVariant = Color(0xFF77746A), outlineVariant = Color(0xFF2C2C25))
            else lightColorScheme(
                primary = Color(0xFF1A1A17), onPrimary = Color(0xFFF5F2EA), background = Color(0xFFF5F2EA), onBackground = Color(0xFF1A1A17),
                surface = Color(0xFFEFEBE1), onSurface = Color(0xFF1A1A17), onSurfaceVariant = Color(0xFF8A877D), outlineVariant = Color(0xFFDCD8CC))
            MaterialTheme(colors) {
                Surface(Modifier.fillMaxSize(), color = colors.background) {
                    CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Sans, fontSize = 15.sp)) { App(player, theme) { theme = it; prefs(this).edit().putString("theme", it).apply() } }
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
    val fade = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(context.checkSelfPermission(permission) == 0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var reload by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(granted, reload) { if (granted) tracks = withContext(Dispatchers.IO) { loadTracks(context) } }

    var tab by remember { mutableIntStateOf(0) }
    var album by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var full by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(player) { while (true) { tick++; delay(500) } }
    tick.let {}
    LaunchedEffect(tab, album) { if (anim) { fade.snapTo(0f); fade.animateTo(1f, tween(250)) } else fade.snapTo(1f) }
    val current = tracks.find { it.id.toString() == player?.currentMediaItem?.mediaId }
    BackHandler(full || album != null || tab != 0) { if (full) full = false else if (album != null) album = null else tab = 0 }

    fun play(list: List<Track>, index: Int) = player?.run { setMediaItems(list.map { it.item() }, index, 0); prepare(); play() }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        AnimatedContent(full, Modifier.weight(1f), label = "player", transitionSpec = {
            if (anim) (slideInVertically { it / 3 } + fadeIn()) togetherWith fadeOut() else EnterTransition.None togetherWith ExitTransition.None
        }) { isFull -> Column(Modifier.fillMaxSize()) {
        if (isFull && current != null && player != null) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Btn(Icons.Outlined.KeyboardArrowDown, "Close") { full = false }
                Cover(current, Modifier.fillMaxWidth(0.8f).aspectRatio(1f))
                Spacer(Modifier.height(20.dp))
                Text(current.title, fontWeight = FontWeight.Medium)
                Text(current.artist, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val length = player.duration.coerceAtLeast(1)
                Slider(player.currentPosition.toFloat().coerceIn(0f, length.toFloat()), { player.seekTo(it.toLong()); tick++ }, valueRange = 0f..length.toFloat())
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Btn(Icons.Outlined.Shuffle, "Shuffle", player.shuffleModeEnabled) { player.shuffleModeEnabled = !player.shuffleModeEnabled }
                    Btn(Icons.Outlined.SkipPrevious, "Previous") { player.seekToPrevious() }
                    Btn(if (player.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, "Play or pause") { if (player.isPlaying) player.pause() else player.play() }
                    Btn(Icons.Outlined.SkipNext, "Next") { player.seekToNext() }
                    Btn(Icons.Outlined.Repeat, "Repeat", player.repeatMode != Player.REPEAT_MODE_OFF) {
                        player.repeatMode = if (player.repeatMode == Player.REPEAT_MODE_OFF) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
                    }
                }
            }
        } else {
            Row(Modifier.padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Search tracks and albums") })
                IconButton({ reload++; scope.launch { spin.snapTo(0f); spin.animateTo(360f, tween(700)) } }) {
                    Icon(Icons.Outlined.Refresh, "Refresh", Modifier.rotate(spin.value))
                }
            }
            val queue = if (tab == 1 && player != null) (0 until player.mediaItemCount).mapNotNull { i -> tracks.find { it.id.toString() == player.getMediaItemAt(i).mediaId } } else emptyList()
            val shown = when {
                query.isNotBlank() -> tracks.filter { it.title.contains(query, true) || it.album.contains(query, true) }
                tab == 1 -> queue
                album != null -> tracks.filter { it.album == album }
                else -> emptyList()
            }
            val title = if (query.isNotBlank()) "Search" else if (tab == 1) "Queue" else if (tab == 2) "Settings" else album ?: "Home"
            Text(title, Modifier.padding(16.dp, 8.dp), fontFamily = Serif, fontSize = 38.sp, lineHeight = 42.sp)
            LazyColumn(Modifier.weight(1f).alpha(fade.value)) {
                if (!granted) item { Button({ ask.launch(permission) }, Modifier.padding(16.dp)) { Text("Allow access to music") } }
                else if (tab == 2 && query.isBlank()) item { Settings(player, tracks.size, theme, onTheme, anim, { anim = it }, { reload++ }) }
                else if (tab == 0 && album == null && query.isBlank()) {
                    val albums = tracks.groupBy { it.album }.toList()
                    itemsIndexed(albums) { _, (name, list) -> Line(list[0], name, "${list.size} tracks") { album = name } }
                } else itemsIndexed(shown) { i, t ->
                    Line(t, t.title, t.artist, t.id == current?.id) { if (tab == 1 && query.isBlank()) player?.run { seekTo(i, 0); play() } else play(shown, i) }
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
                    Btn(if (player.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, "Play or pause") { if (player.isPlaying) player.pause() else player.play() }
                    Btn(Icons.Outlined.SkipNext, "Next") { player.seekToNext() }
                }
            }
        }
        } }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceAround) {
            listOf(Icons.Outlined.Home, Icons.Outlined.QueueMusic, Icons.Outlined.Tune).forEachIndexed { i, icon ->
                Btn(icon, listOf("Home", "Queue", "Settings")[i], tab == i) { tab = i; album = null; full = false; query = "" }
            }
        }
    }
}

@Composable
fun Btn(icon: ImageVector, label: String, on: Boolean = false, click: () -> Unit) {
    IconButton(click) { Icon(icon, label, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)) }
}

@Composable
fun Cover(track: Track, modifier: Modifier) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, track.id) {
        value = withContext(Dispatchers.IO) { runCatching { context.contentResolver.loadThumbnail(track.uri, Size(512, 512), null).asImageBitmap() }.getOrNull() }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surface), Alignment.Center) {
        image?.let { Image(it, null, Modifier.fillMaxSize()) } ?: Text(track.album.take(1), fontFamily = Serif, fontSize = 22.sp)
    }
}

@Composable
fun Line(cover: Track, title: String, sub: String, on: Boolean = false, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(cover, Modifier.size(44.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
            Text(sub, maxLines = 1, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
