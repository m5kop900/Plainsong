package com.simple.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val tabs = listOf("Text", "Sync", "Preview")

/** make or fix the .lrc of one song: write the words, tap to stamp each line, preview, save */
@Composable
fun LrcEditor(track: Track, player: Player, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf("") }
    var head by remember { mutableStateOf(emptyList<String>()) }
    var lines by remember { mutableStateOf(emptyList<LrcLine>()) }
    var cursor by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var leaving by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var position by remember { mutableLongStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    val id = "${track.id}"

    LaunchedEffect(Unit) {
        val start = withContext(Dispatchers.IO) {
            LrcFiles.read(context, track.path) ?: runCatching { tagsOf(context, track).lyrics }.getOrDefault("")
        }
        text = formatLrc(parseLrc(start))
        saved = text
        loading = false
    }

    /** puts this song in the player without throwing away the queue */
    fun load() {
        val at = (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == id }
        if (at == null) {
            val next = if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1
            player.addMediaItem(next, track.item())
            player.seekTo(next, 0)
        } else if (at != player.currentMediaItemIndex) player.seekTo(at, 0)
        player.prepare()
    }
    DisposableEffect(player) {
        val repeat = player.repeatMode
        if (player.currentMediaItem?.mediaId != id) { player.pause(); load() }
        // stay on this song when it ends
        player.repeatMode = Player.REPEAT_MODE_ONE
        onDispose {
            player.repeatMode = repeat
            player.setPlaybackSpeed(prefs(context).getFloat("speed", 1f))
        }
    }
    LaunchedEffect(player) {
        while (true) {
            here = player.currentMediaItem?.mediaId == id
            position = if (here) player.currentPosition else 0
            playing = here && player.isPlaying
            delay(80)
        }
    }

    /** the text box and the line list are two views of the same words */
    fun go(to: Int) {
        if (tab == 0 && to != 0) {
            val parsed = parseLrc(text)
            head = parsed.head
            lines = parsed.lines
            cursor = lines.indexOfFirst { it.time < 0 }.let { if (it < 0) 0 else it }
        } else if (tab != 0 && to == 0) text = formatLrc(Lrc(head, lines))
        tab = to
    }
    fun current() = if (tab == 0) formatLrc(parseLrc(text)) else formatLrc(Lrc(head, lines))
    fun leave() { if (current() != saved && !loading) leaving = true else close() }
    BackHandler { leave() }

    fun set(i: Int, line: LrcLine) { lines = lines.toMutableList().also { it[i] = line } }
    fun nudge(i: Int, delta: Long) { if (lines[i].time >= 0) set(i, lines[i].copy(time = maxOf(0, lines[i].time + delta))) }
    fun play() {
        if (!here) load()
        if (player.isPlaying) player.pause() else player.play()
    }

    fun write() {
        val out = current()
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { LrcFiles.write(context, track.path, out) } }
            result.onSuccess {
                saved = out
                Editors.lyricsVersion++
                Toast.makeText(context, tr("Saved next to the song"), Toast.LENGTH_SHORT).show()
            }.onFailure {
                Diag.log("lrc save failed: ${it.message}")
                Toast.makeText(context, tr("Could not save: %s", tr(it.message.orEmpty())), Toast.LENGTH_LONG).show()
            }
        }
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { LrcFiles.allow(context, uri) }
            if (LrcFiles.tree(context, track.path, true) != null) write()
            else Toast.makeText(context, tr("That folder does not contain this song"), Toast.LENGTH_LONG).show()
        }
    }
    fun save() {
        if (LrcFiles.tree(context, track.path, true) != null) write()
        else {
            Toast.makeText(context, tr("Choose the music folder that holds this song"), Toast.LENGTH_LONG).show()
            folder.launch(null)
        }
    }

    if (leaving) AlertDialog({ leaving = false }, title = { Text(tr("Leave without saving?")) },
        confirmButton = { TextButton({ leaving = false; close() }) { Text(tr("Leave")) } },
        dismissButton = { TextButton({ leaving = false }) { Text(tr("Stay")) } })
    editing?.let { i -> if (i in lines.indices) LineDialog(lines[i], { editing = null }) { set(i, it); editing = null } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().imePadding()) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Btn(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back"), true) { leave() }
                Text(track.title, Modifier.weight(1f).padding(start = 8.dp), fontSize = 18.sp, maxLines = 1)
                Button({ save() }, enabled = !loading && current().isNotBlank()) { Text(tr("Save")) }
            }
            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                tabs.forEachIndexed { i, name -> FilterChip(tab == i, { go(i) }, { Text(tr(name)) }) }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (tab == 0) OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().weight(1f).padding(16.dp),
                placeholder = { Text(tr("Paste or type the lyrics, one line per row")) })
            else {
                val state = rememberLazyListState()
                val singing = lineAt(lines, position)
                val follow = if (tab == 2) singing else cursor
                LaunchedEffect(follow, tab) { if (follow >= 0) state.animateScrollToItem(maxOf(follow - 2, 0)) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state) {
                    itemsIndexed(lines) { i, line ->
                        if (tab == 2) Text(line.text, Modifier.fillMaxWidth().padding(8.dp), fontSize = 22.sp, lineHeight = 30.sp,
                            textAlign = TextAlign.Center,
                            color = if (i == singing) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant)
                        else Column(Modifier.fillMaxWidth()
                            .background(if (i == cursor) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background)
                            .clickable { cursor = i }.padding(16.dp, 8.dp)) {
                            Row {
                                Text(if (line.time < 0) "--:--.--" else stampText(line.time), Modifier.width(84.dp), fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(line.text.ifEmpty { "♪" }, Modifier.weight(1f))
                            }
                            if (i == cursor) Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TextButton({ nudge(i, -100) }) { Text("−0.1s") }
                                TextButton({ nudge(i, 100) }) { Text("+0.1s") }
                                TextButton({ if (!here) load(); player.seekTo(maxOf(0, line.time)); player.play() }, enabled = line.time >= 0) { Text(tr("Play here")) }
                                TextButton({ editing = i }) { Text(tr("Edit")) }
                                TextButton({ set(i, line.copy(time = -1)) }) { Text(tr("Clear time")) }
                                TextButton({ lines = lines.toMutableList().also { it.add(i + 1, LrcLine(-1, "")) }; cursor = i + 1; editing = i + 1 }) { Text(tr("Add below")) }
                                TextButton({ lines = lines.filterIndexed { n, _ -> n != i }; cursor = minOf(i, maxOf(0, lines.lastIndex)) }) { Text(tr("Delete")) }
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stampText(position), Modifier.width(84.dp))
                    Btn(Icons.Outlined.Replay, tr("Back 3 seconds"), true) { if (here) player.seekTo(maxOf(0, player.currentPosition - 3000)) }
                    Btn(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, tr("Play or pause"), true) { play() }
                    Spacer(Modifier.weight(1f))
                    listOf(0.5f, 0.75f, 1f).forEach {
                        FilterChip(speed == it, { speed = it; player.setPlaybackSpeed(it) }, { Text("${it}x") }, Modifier.padding(start = 4.dp))
                    }
                }
                if (tab == 1) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Shift all"), fontSize = 13.sp)
                        listOf(-500L to "−0.5", -100L to "−0.1", 100L to "+0.1", 500L to "+0.5").forEach { (delta, label) ->
                            TextButton({ lines = shiftLines(lines, delta) }) { Text(label) }
                        }
                    }
                    Row(Modifier.padding(16.dp, 4.dp), Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({
                            if (cursor > 0) { cursor--; set(cursor, lines[cursor].copy(time = -1)) }
                        }, enabled = cursor > 0 && lines.isNotEmpty()) { Text(tr("Undo")) }
                        Button({
                            set(cursor, lines[cursor].copy(time = player.currentPosition))
                            cursor++
                        }, Modifier.weight(1f).height(56.dp), enabled = here && cursor in lines.indices) { Text(tr("Stamp line")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LineDialog(line: LrcLine, close: () -> Unit, done: (LrcLine) -> Unit) {
    var words by remember { mutableStateOf(line.text) }
    var time by remember { mutableStateOf(if (line.time < 0) "" else stampText(line.time)) }
    val parsed = if (time.isBlank()) -1L else parseLrc("[${time.trim()}]x").lines.firstOrNull()?.takeIf { it.text == "x" }?.time?.takeIf { it >= 0 }
    AlertDialog(close, title = { Text(tr("Line")) },
        text = {
            Column {
                OutlinedTextField(words, { words = it }, label = { Text(tr("Words")) })
                OutlinedTextField(time, { time = it }, label = { Text(tr("Time (mm:ss.xx)")) }, singleLine = true, isError = parsed == null)
            }
        },
        confirmButton = { TextButton({ parsed?.let { done(LrcLine(it, words.replace('\n', ' ').trim())) } }, enabled = parsed != null) { Text(tr("OK")) } },
        dismissButton = { TextButton(close) { Text(tr("Cancel")) } })
}
